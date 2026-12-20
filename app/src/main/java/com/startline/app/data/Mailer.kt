package com.startline.app.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.net.ssl.SSLSocket

/**
 * Настройка SMTP. Значения берутся из BuildConfig (файл mail.properties,
 * который не попадает в git) или из настроек в приложении; пароль в SharedPreferences
 * хранится зашифрованным через Android Keystore.
 */
data class MailConfig(
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val from: String,
    val useStartTls: Boolean = true,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && user.isNotBlank() && password.isNotBlank() && from.isNotBlank()
}

class MailException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Отправка письма по SMTP (EHLO, STARTTLS, AUTH LOGIN). Без сторонних библиотек.
 *
 * Безопасность:
 *  - при useStartTls=true и порте 465 используется неявный TLS (SMTPS), иначе — STARTTLS (ожидается код 220);
 *  - у TLS-сокета включается проверка имени хоста (endpointIdentificationAlgorithm = "HTTPS");
 *  - AUTH LOGIN без TLS разрешён только для loopback-адресов (локальные тесты);
 *  - заголовки и адреса проверяются на CR/LF-инъекции;
 *  - чтение ответов SMTP побайтовое, без буферизации «вперёд», чтобы после STARTTLS
 *    в сокете не осталось незашифрованных данных, подсунутых до рукопожатия.
 */
class MailSender(private val config: MailConfig) {

    /** Собирает письмо RFC 2822. Точки в начале строки удваиваются (dot-stuffing). */
    fun buildMessage(from: String, to: String, subject: String, body: String): String {
        checkHeaderValue("Отправитель", from)
        checkHeaderValue("Получатель", to)
        checkHeaderValue("Тема", subject)
        val sb = StringBuilder()
        sb.append("From: ").append(from).append("\r\n")
        sb.append("To: ").append(to).append("\r\n")
        sb.append("Subject: ").append(encodeHeader(subject)).append("\r\n")
        sb.append("Date: ").append(ZonedDateTime.now().format(RFC_DATE)).append("\r\n")
        sb.append("MIME-Version: 1.0\r\n")
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n")
        sb.append("Content-Transfer-Encoding: 8bit\r\n")
        sb.append("\r\n")
        val normalized = body.replace("\r\n", "\n").replace('\r', '\n')
        for (line in normalized.split("\n")) {
            if (line.startsWith(".")) sb.append(".")
            sb.append(line).append("\r\n")
        }
        return sb.toString()
    }

    /** Отправляет письмо. Бросает MailException, если сервер отказал или настройки небезопасны. */
    fun send(to: String, subject: String, body: String) {
        if (!config.isConfigured) throw MailException("Почта не настроена")
        validateAddress("отправителя", config.from)
        validateAddress("получателя", to)
        checkHeaderValue("Тема", subject)
        val implicitTls = config.useStartTls && config.port == 465
        if (!config.useStartTls && !isLoopback(config.host)) {
            throw MailException(
                "AUTH LOGIN без TLS передаёт пароль открытым текстом. " +
                    "Включите STARTTLS (порт 587) или SMTPS (порт 465)."
            )
        }
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(config.host, config.port), 25_000)
            socket.soTimeout = 30_000
            var reader: SmtpReader
            var out: OutputStream
            if (implicitTls) {
                val tls = upgradeTls(socket)
                reader = SmtpReader(tls.getInputStream())
                out = tls.getOutputStream()
            } else {
                reader = SmtpReader(socket.getInputStream())
                out = socket.getOutputStream()
            }

            expect(reader, 220)
            command(out, reader, "EHLO mobile", 250)

            if (config.useStartTls && !implicitTls) {
                command(out, reader, "STARTTLS", 220)
                val tls = upgradeTls(socket)
                reader = SmtpReader(tls.getInputStream())
                out = tls.getOutputStream()
                command(out, reader, "EHLO mobile", 250)
            }

            command(out, reader, "AUTH LOGIN", 334)
            command(out, reader, b64(config.user), 334)
            command(out, reader, b64(config.password), 235)
            command(out, reader, "MAIL FROM:<${config.from}>", 250)
            command(out, reader, "RCPT TO:<$to>", 250)
            command(out, reader, "DATA", 354)
            out.write(buildMessage(config.from, to, subject, body).toByteArray(Charsets.UTF_8))
            // Терминатор тела письма — строка из одной точки.
            out.write(".\r\n".toByteArray(Charsets.UTF_8))
            out.flush()
            expect(reader, 250)
            runCatching { command(out, reader, "QUIT", 221) }
        } catch (e: MailException) {
            throw e
        } catch (e: IOException) {
            throw MailException("Не удалось отправить письмо: ${e.message}", e)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun upgradeTls(socket: Socket): SSLSocket {
        val ssl = javax.net.ssl.SSLContext.getDefault().socketFactory
            .createSocket(socket, config.host, config.port, true) as SSLSocket
        ssl.soTimeout = 30_000
        ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        ssl.startHandshake()
        return ssl
    }

    private fun command(out: OutputStream, reader: SmtpReader, text: String, expected: Int) {
        out.write((text + "\r\n").toByteArray(Charsets.UTF_8))
        out.flush()
        expect(reader, expected)
    }

    /** Читает ответ SMTP; многострочный ответ (250-…) доводится до последней строки. */
    private fun expect(reader: SmtpReader, expected: Int) {
        var line = reader.readLine() ?: throw MailException("SMTP закрыл соединение без ответа")
        while (line.length >= 4 && line[3] == '-') {
            line = reader.readLine() ?: throw MailException("SMTP закрыл соединение без ответа")
        }
        val code = line.take(3).toIntOrNull()
        if (code != expected || (line.length > 3 && line[3] != ' ')) {
            throw MailException("SMTP ответил: $line")
        }
    }

    private fun b64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    /** Тема с кириллицей кодируется как MIME encoded-word, иначе сервер её испортит. */
    private fun encodeHeader(value: String): String {
        if (value.all { it.code < 128 }) return value
        return "=?UTF-8?B?" + b64(value) + "?="
    }

    private fun checkHeaderValue(name: String, value: String) {
        if (value.any { it == '\r' || it == '\n' }) {
            throw MailException("Недопустимые символы перевода строки в поле «$name»")
        }
    }

    private fun validateAddress(label: String, value: String) {
        val address = value.trim()
        checkHeaderValue(label, address)
        if (CRLF_ADDRESS.containsMatchIn(address) || !EMAIL_REGEX.matches(address)) {
            throw MailException("Некорректный адрес $label")
        }
    }

    private fun isLoopback(host: String): Boolean {
        val h = host.trim().lowercase()
        return h == "localhost" || h == "::1" || h == "[::1]" || h.startsWith("127.")
    }

    /** Побайтовое чтение строки ответа SMTP без чтения «вперёд» за пределы строки. */
    private class SmtpReader(private val input: InputStream) {
        fun readLine(): String? {
            val buffer = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) {
                    return if (buffer.size() == 0) null else buffer.toString(Charsets.UTF_8.name())
                }
                if (b == '\n'.code) {
                    val bytes = buffer.toByteArray()
                    val len = if (bytes.isNotEmpty() && bytes[bytes.size - 1] == '\r'.code.toByte()) {
                        bytes.size - 1
                    } else {
                        bytes.size
                    }
                    return String(bytes, 0, len, Charsets.UTF_8)
                }
                buffer.write(b)
                if (buffer.size() > MAX_LINE_BYTES) throw IOException("Слишком длинная строка ответа SMTP")
            }
        }
    }

    private companion object {
        val RFC_DATE: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
        val EMAIL_REGEX = Regex("^[^@\\s<>\\r\\n]+@[^@\\s<>\\r\\n]+\\.[^@\\s<>\\r\\n]+$")
        val CRLF_ADDRESS = Regex("[\\r\\n]")
        const val MAX_LINE_BYTES = 16 * 1024
    }
}

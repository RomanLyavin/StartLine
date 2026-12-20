package com.startline.app.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Текст писем с одноразовым кодом (подтверждение почты, сброс пароля).
 * Пароль аккаунта в письмо не попадает: письмо — незащищённый канал,
 * а код действует ограниченное время и одноразово.
 */
object WelcomeMail {
    const val SUBJECT = "StartLine: код подтверждения почты"
    const val RESET_SUBJECT = "StartLine: код восстановления пароля"
    const val CODE_TTL_MINUTES = 10

    fun body(email: String, code: String, at: Instant = Instant.now(), purpose: String = "подтверждения почты"): String {
        val local = at.atZone(ZoneId.systemDefault()).format(
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        )
        return buildString {
            append("StartLine: код для $purpose.\n\n")
            append("Email: ").append(email).append("\n")
            append("Код: ").append(code).append("\n")
            append("Запрошено: ").append(local).append("\n\n")
            append("Код действует $CODE_TTL_MINUTES минут и может быть использован один раз.\n")
            append("Никому его не сообщайте. Если вы не запрашивали код, просто проигнорируйте письмо.\n")
        }
    }
}

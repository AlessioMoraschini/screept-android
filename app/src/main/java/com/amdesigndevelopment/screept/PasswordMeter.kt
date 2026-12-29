package com.amdesigndevelopment.screept

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** How strong a password is, more or less: the same estimate and the same words as the Crypter on the desktop (SecurityBadge, PasswordStrength) */
object PasswordMeter {

    private val levels = listOf(0 to R.string.strength_0, 28 to R.string.strength_1, 40 to R.string.strength_2, 56 to R.string.strength_3,
        72 to R.string.strength_4, 88 to R.string.strength_5, 104 to R.string.strength_6)
    const val FAIR = 40
    const val GOOD = 60
    /** The bar is full here */
    const val FULL = 104

    private val famous = listOf("password", "passw0rd", "admin", "welcome", "letmein", "iloveyou", "monkey", "dragon", "master", "login", "sunshine", "princess", "football",
        "trustno1", "batman", "superman", "123456", "111111", "abc123", "hello", "secret", "qwerty", "azerty", "qwertz", "asdf", "zxcv", "1234", "abcd", "4321")

    fun words(bits: Int): Int = levels.last { bits >= it.first }.second

    fun bits(password: String): Int {
        val pool = (if (password.any(Char::isLowerCase)) 26 else 0) + (if (password.any(Char::isUpperCase)) 26 else 0) +
            (if (password.any(Char::isDigit)) 10 else 0) + (if (password.any { !it.isLowerCase() && !it.isUpperCase() && !it.isDigit() }) 33 else 0)
        val known = BooleanArray(password.length)
        for (word in famous) {
            var at = password.indexOf(word, ignoreCase = true)
            while (at >= 0) {
                known.fill(true, at, at + word.length)
                at = password.indexOf(word, at + 1, ignoreCase = true)
            }
        }
        val length = min((password.length - known.count { it }).toDouble(), password.toSet().size * 1.5)
        return (length * (ln(max(pool, 2).toDouble()) / ln(2.0)) * 0.8).toInt()
    }
}

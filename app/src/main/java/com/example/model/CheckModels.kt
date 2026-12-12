package com.example.model

enum class AccountStatus {
    QUEUED,
    CHECKING,
    EXISTS,
    NOT_FOUND,
    SUSPENDED,
    ERROR,
}

enum class CheckFilter(val label: String) {
    ALL("All"),
    EXISTS("Exists"),
    NOT_FOUND("Not Found"),
    OTHER("Pending / Error"),
}

enum class CheckSpeed(val label: String, val delayMs: Long) {
    TURBO("Turbo (0s)", 0L),
    FAST("Fast (0.3s)", 300L),
    SAFE("Safe (1.2s)", 1200L),
}

enum class ConcurrencyMode(val label: String, val workers: Int) {
    SERIAL_1X("1x Serial", 1),
    PARALLEL_3X("3x Parallel", 3),
    PARALLEL_4X("4x Parallel", 4),
}

data class UsernameCheckItem(
    val id: String,
    val index: Int,
    val username: String,
    val url: String = "https://x.com/$username",
    val status: AccountStatus = AccountStatus.QUEUED,
    val detail: String = "",
    val checkedAtMillis: Long? = null,
)

object UsernameParser {
    private val delimiterRegex = Regex("[\\s,;]+")
    private val urlPrefixRegex = Regex(
        pattern = "^(?:https?://)?(?:www\\.|mobile\\.)?(?:x\\.com|twitter\\.com)/+",
        option = RegexOption.IGNORE_CASE
    )

    fun normalizeSingle(rawToken: String): String? {
        var token = rawToken.trim()
        if (token.isEmpty()) return null

        token = urlPrefixRegex.replace(token, "")
        token = token.substringBefore('?').substringBefore('#').substringBefore('/')
        token = token.trim().trimStart('@')

        token = token.trimEnd('.', ',', ';', ':', ')', ']', '>', '"', '\'')
            .trimStart('(', '[', '<', '"', '\'')

        if (token.isEmpty()) return null
        val lower = token.lowercase()
        if (lower in setOf("home", "explore", "notifications", "messages", "search", "settings", "i")) {
            return null
        }
        return token
    }

    fun parseBatch(rawInput: String, existingUsernamesLower: Set<String> = emptySet()): List<String> {
        if (rawInput.isBlank()) return emptyList()
        val seen = existingUsernamesLower.toMutableSet()
        val result = mutableListOf<String>()

        rawInput.split(delimiterRegex).forEach { part ->
            val cleaned = normalizeSingle(part)
            if (cleaned != null) {
                val key = cleaned.lowercase()
                if (seen.add(key)) {
                    result.add(cleaned)
                }
            }
        }
        return result
    }
}

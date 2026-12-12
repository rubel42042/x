package com.example.model

enum class SocialPlatform(
    val displayName: String,
    val shortLabel: String,
    val domain: String,
) {
    X(displayName = "X (Twitter)", shortLabel = "X", domain = "x.com"),
    INSTAGRAM(displayName = "Instagram", shortLabel = "IG", domain = "instagram.com"),
}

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
    val platform: SocialPlatform = SocialPlatform.X,
    val url: String = when (platform) {
        SocialPlatform.X -> "https://x.com/$username"
        SocialPlatform.INSTAGRAM -> "https://www.instagram.com/$username/"
    },
    val status: AccountStatus = AccountStatus.QUEUED,
    val detail: String = "",
    val checkedAtMillis: Long? = null,
) {
    val displayUrl: String
        get() = "${platform.domain}/$username"
}

data class ParsedTarget(
    val username: String,
    val platform: SocialPlatform,
)

object UsernameParser {
    private val delimiterRegex = Regex("[\\s,;]+")
    private val xUrlPrefixRegex = Regex(
        pattern = "^(?:https?://)?(?:www\\.|mobile\\.)?(?:x\\.com|twitter\\.com)/+",
        option = RegexOption.IGNORE_CASE
    )
    private val igUrlPrefixRegex = Regex(
        pattern = "^(?:https?://)?(?:www\\.|m\\.)?(?:instagram\\.com|instagr\\.am)/+",
        option = RegexOption.IGNORE_CASE
    )

    private val reservedXRoutes = setOf(
        "home", "explore", "notifications", "messages", "search", "settings", "i"
    )
    private val reservedIgRoutes = setOf(
        "p", "reel", "reels", "stories", "explore", "accounts", "direct", "tv", "about"
    )

    fun normalizeSingle(rawToken: String): String? {
        return parseToken(rawToken, SocialPlatform.X)?.username
    }

    fun parseToken(rawToken: String, defaultPlatform: SocialPlatform): ParsedTarget? {
        var token = rawToken.trim()
        if (token.isEmpty()) return null

        val detectedPlatform = when {
            igUrlPrefixRegex.containsMatchIn(token) -> {
                token = igUrlPrefixRegex.replace(token, "")
                SocialPlatform.INSTAGRAM
            }
            xUrlPrefixRegex.containsMatchIn(token) -> {
                token = xUrlPrefixRegex.replace(token, "")
                SocialPlatform.X
            }
            else -> defaultPlatform
        }

        token = token.substringBefore('?').substringBefore('#').substringBefore('/')
        token = token.trim().trimStart('@')

        token = token.trimEnd('.', ',', ';', ':', ')', ']', '>', '"', '\'')
            .trimStart('(', '[', '<', '"', '\'')

        if (token.isEmpty()) return null
        val lower = token.lowercase()
        val reserved = when (detectedPlatform) {
            SocialPlatform.X -> reservedXRoutes
            SocialPlatform.INSTAGRAM -> reservedIgRoutes
        }
        if (lower in reserved) {
            return null
        }
        return ParsedTarget(username = token, platform = detectedPlatform)
    }

    fun parseBatch(
        rawInput: String,
        existingUsernamesLower: Set<String> = emptySet(),
    ): List<String> {
        return parseBatchTargets(
            rawInput = rawInput,
            defaultPlatform = SocialPlatform.X,
            existingKeys = existingUsernamesLower.map { "${SocialPlatform.X.name}:$it" }.toSet(),
        ).map { it.username }
    }

    fun parseBatchTargets(
        rawInput: String,
        defaultPlatform: SocialPlatform,
        existingKeys: Set<String> = emptySet(),
    ): List<ParsedTarget> {
        if (rawInput.isBlank()) return emptyList()
        val seen = existingKeys.toMutableSet()
        val result = mutableListOf<ParsedTarget>()

        rawInput.split(delimiterRegex).forEach { part ->
            val parsed = parseToken(part, defaultPlatform)
            if (parsed != null) {
                val key = "${parsed.platform.name}:${parsed.username.lowercase()}"
                if (seen.add(key)) {
                    result.add(parsed)
                }
            }
        }
        return result
    }
}

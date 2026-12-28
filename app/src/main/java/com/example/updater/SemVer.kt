package com.example.updater

/**
 * Strict SemVer 2.0.0 parser and comparator (including prerelease identifiers).
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: List<String> = emptyList()
) : Comparable<SemVer> {

    val canonical: String
        get() = buildString {
            append(major).append('.').append(minor).append('.').append(patch)
            if (prerelease.isNotEmpty()) {
                append('-').append(prerelease.joinToString("."))
            }
        }

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val thisHasPre = prerelease.isNotEmpty()
        val otherHasPre = other.prerelease.isNotEmpty()
        if (!thisHasPre && !otherHasPre) return 0
        if (!thisHasPre) return 1
        if (!otherHasPre) return -1

        val maxLen = maxOf(prerelease.size, other.prerelease.size)
        for (i in 0 until maxLen) {
            if (i >= prerelease.size) return -1
            if (i >= other.prerelease.size) return 1
            val a = prerelease[i]
            val b = other.prerelease[i]
            if (a == b) continue

            val aNum = a.toLongOrNull()
            val bNum = b.toLongOrNull()
            return when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers always have lower precedence than non-numeric
                bNum != null -> 1
                else -> a.compareTo(b)
            }
        }
        return 0
    }

    companion object {
        private val CORE_REGEX = Regex(
            "^v?(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$"
        )
        private val PRE_ID_REGEX = Regex("^[0-9A-Za-z-]+$")
        private val NUMERIC_LEADING_ZERO = Regex("^0\\d+$")

        fun parse(raw: String): SemVer? {
            val trimmed = raw.trim()
            val match = CORE_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val preRaw = match.groupValues[4]

            val preParts = if (preRaw.isEmpty()) {
                emptyList()
            } else {
                val parts = preRaw.split(".")
                if (parts.any { it.isEmpty() || !PRE_ID_REGEX.matches(it) || NUMERIC_LEADING_ZERO.matches(it) }) {
                    return null
                }
                parts
            }
            return SemVer(major, minor, patch, preParts)
        }
    }
}

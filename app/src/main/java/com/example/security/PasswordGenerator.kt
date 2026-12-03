package com.example.security

import java.security.SecureRandom
import kotlin.math.log2

enum class PasswordStrength(val label: String, val scoreStep: Int) {
    WEAK("WEAK", 1),
    FAIR("FAIR", 2),
    GOOD("GOOD", 3),
    STRONG("STRONG", 4),
    FORTIFIED("FORTIFIED", 5),
}

data class PasswordGenOptions(
    val length: Int = 20,
    val includeUppercase: Boolean = true,
    val includeLowercase: Boolean = true,
    val includeDigits: Boolean = true,
    val includeSymbols: Boolean = true,
    val excludeAmbiguous: Boolean = true,
)

data class PassphraseGenOptions(
    val wordCount: Int = 5,
    val separator: String = "-",
    val capitalize: Boolean = true,
    val includeNumber: Boolean = true,
)

object PasswordGenerator {
    private val random = SecureRandom()

    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val UPPER_UNAMBIGUOUS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val LOWER_UNAMBIGUOUS = "abcdefghijkmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val DIGITS_UNAMBIGUOUS = "23456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}?"

    private val WORD_LIST = listOf(
        "anchor", "apex", "archive", "atlas", "aurora", "axis", "badge", "basalt",
        "beacon", "birch", "bison", "blade", "boulder", "bridge", "bronze", "canyon",
        "carbon", "cedar", "cipher", "citadel", "cobalt", "comet", "compass", "copper",
        "coral", "crater", "crest", "crown", "crystal", "cypress", "delta", "drift",
        "dune", "echo", "eclipse", "ember", "enigma", "epoch", "falcon", "fjord",
        "flint", "forest", "forge", "fossil", "frost", "galaxy", "garnet", "glacier",
        "granite", "harbor", "haven", "helix", "horizon", "indigo", "iron", "island",
        "ivory", "jasper", "jet", "juniper", "keel", "kernel", "kestrel", "keystone",
        "kinetic", "lagoon", "lantern", "larch", "laser", "lattice", "laurel", "ledger",
        "lumen", "lynx", "magnet", "maple", "marble", "matrix", "meadow", "mercury",
        "mesa", "meteor", "mineral", "mirage", "monolith", "monsoon", "mosaic", "nebula",
        "nexus", "nickel", "nimbus", "nomad", "north", "nova", "oak", "obsidian",
        "octave", "onyx", "orbit", "orchid", "osprey", "oxide", "palisade", "panther",
        "paradox", "pebble", "pendulum", "phoenix", "pillar", "pine", "pioneer", "pixel",
        "plasma", "plateau", "plume", "polar", "prism", "pulse", "pylon", "quantum",
        "quarry", "quartz", "quasar", "quiver", "radar", "radius", "rapids", "raven",
        "reactor", "reef", "relic", "ridge", "ripple", "river", "rocket", "rune",
        "sable", "saffron", "saturn", "scalar", "scepter", "sequoia", "shadow", "shield",
        "shimmer", "sierra", "signal", "silica", "silver", "slate", "solstice", "sonar",
        "spark", "spectrum", "sphere", "spire", "spruce", "starlight", "stealth", "steel",
        "stellar", "stone", "storm", "stratos", "summit", "sundial", "surge", "symbol",
        "talon", "tarmac", "tempest", "terra", "thistle", "thunder", "timber", "titan",
        "topaz", "torch", "torrent", "tower", "transit", "trench", "trident", "tundra",
        "turbine", "umbra", "unison", "valley", "valor", "vanguard", "vector", "velvet",
        "vertex", "vesper", "vessel", "vibrant", "vigil", "vortex", "warden", "watch",
        "whisper", "willow", "winter", "xenon", "zenith", "zephyr", "zircon", "zodiac",
    )

    fun generatePassword(options: PasswordGenOptions): String {
        val pools = mutableListOf<String>()
        if (options.includeUppercase) {
            pools.add(if (options.excludeAmbiguous) UPPER_UNAMBIGUOUS else UPPER)
        }
        if (options.includeLowercase) {
            pools.add(if (options.excludeAmbiguous) LOWER_UNAMBIGUOUS else LOWER)
        }
        if (options.includeDigits) {
            pools.add(if (options.excludeAmbiguous) DIGITS_UNAMBIGUOUS else DIGITS)
        }
        if (options.includeSymbols) {
            pools.add(SYMBOLS)
        }
        if (pools.isEmpty()) {
            pools.add(LOWER_UNAMBIGUOUS)
            pools.add(DIGITS_UNAMBIGUOUS)
        }

        val targetLength = options.length.coerceIn(8, 64)
        val combined = pools.joinToString("")
        val chars = CharArray(targetLength)
        var idx = 0
        for (pool in pools) {
            if (idx < targetLength) {
                chars[idx++] = pool[random.nextInt(pool.length)]
            }
        }
        while (idx < targetLength) {
            chars[idx++] = combined[random.nextInt(combined.length)]
        }
        // Cryptographic Fisher-Yates shuffle
        for (i in chars.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars)
    }

    fun generatePassphrase(options: PassphraseGenOptions): String {
        val count = options.wordCount.coerceIn(3, 8)
        val words = MutableList(count) {
            val word = WORD_LIST[random.nextInt(WORD_LIST.size)]
            if (options.capitalize) word.replaceFirstChar { it.uppercaseChar() } else word
        }
        if (options.includeNumber) {
            val slot = random.nextInt(words.size)
            words[slot] = words[slot] + (10 + random.nextInt(90))
        }
        return words.joinToString(options.separator)
    }

    fun estimateEntropyBits(password: String): Double {
        if (password.isEmpty()) return 0.0
        var poolSize = 0
        if (password.any { it.isLowerCase() }) poolSize += 26
        if (password.any { it.isUpperCase() }) poolSize += 26
        if (password.any { it.isDigit() }) poolSize += 10
        if (password.any { !it.isLetterOrDigit() }) poolSize += 32
        if (poolSize == 0) poolSize = 10
        val uniqueRatio = password.toSet().size.toDouble() / password.length.toDouble()
        val rawBits = password.length * log2(poolSize.toDouble())
        return rawBits * (0.55 + 0.45 * uniqueRatio)
    }

    fun evaluateStrength(password: String): PasswordStrength {
        if (password.length < 8) return PasswordStrength.WEAK
        val lower = password.lowercase()
        val commonWeak = listOf("password", "123456", "qwerty", "admin", "letmein", "welcome", "pass123")
        if (commonWeak.any { lower.contains(it) } && password.length < 14) {
            return PasswordStrength.WEAK
        }
        val bits = estimateEntropyBits(password)
        return when {
            bits < 38.0 -> PasswordStrength.WEAK
            bits < 55.0 -> PasswordStrength.FAIR
            bits < 72.0 -> PasswordStrength.GOOD
            bits < 95.0 -> PasswordStrength.STRONG
            else -> PasswordStrength.FORTIFIED
        }
    }
}

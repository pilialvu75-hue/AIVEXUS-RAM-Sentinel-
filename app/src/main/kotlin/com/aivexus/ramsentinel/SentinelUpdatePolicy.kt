package com.aivexus.ramsentinel

internal object SentinelUpdatePolicy {
    const val PACKAGE = "com.aivexus.ramsentinel"
    const val APK = "RAM-Sentinel-Android-beta.apk"
    const val MAX_BYTES = 50L * 1024 * 1024
    private val betaTag = Regex("sentinel-android-beta-([1-9][0-9]{0,8})")
    private val sha = Regex("[0-9a-f]{64}")

    fun build(tag: String): Long? = betaTag.matchEntire(tag)?.groupValues?.get(1)?.toLongOrNull()

    fun assetUrl(tag: String) =
        "https://github.com/pilialvu75-hue/AIVEXUS-RAM-Sentinel-/releases/download/$tag/$APK"

    fun digest(value: String): String? {
        val hex = value.removePrefix("sha256:")
        return hex.takeIf { value.startsWith("sha256:") && sha.matches(hex) }
    }

    fun accept(installed: Long, offered: Long, actual: Long, packageName: String?,
               debuggable: Boolean, currentSigners: Set<String>, candidateSigners: Set<String>): Boolean =
        installed > 0 && offered > installed && actual == offered && packageName == PACKAGE &&
            !debuggable && currentSigners.isNotEmpty() && currentSigners == candidateSigners
}

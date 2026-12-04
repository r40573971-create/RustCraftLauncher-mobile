
package dev.rustcraft.launcher

object RuntimeCatalog {

    const val PLATFORM = "android-arm64"
    const val ARCHITECTURE = "aarch64"
    const val ABI = "arm64-v8a"

    private const val JAVA8_URL =
        "https://github.com/r40573971-create/angelauramc-openjdk-build/releases/download/jre8-android-arm64/jdk8-android-arm64-20261203-release.tar.xz"

    private const val JAVA8_SHA256 =
        "fa1c553658dcac5f80addd508de266836c770e84262c978732c050e457bb88d7"

    enum class ArchiveType {
        ZIP,
        TAR_XZ,
        TAR_GZ
    }

    enum class RuntimeStatus {
        NOT_CONFIGURED,
        READY
    }

    data class RuntimePackage(
        val javaMajor: Int,
        val platform: String,
        val architecture: String,
        val archiveType: ArchiveType,
        val downloadUrl: String?,
        val sha256: String?,
        val fileName: String?,
        val status: RuntimeStatus
    )

    private val packages = mapOf(
        8 to RuntimePackage(
            javaMajor = 8,
            platform = PLATFORM,
            architecture = ARCHITECTURE,
            archiveType = ArchiveType.TAR_XZ,
            downloadUrl = JAVA8_URL,
            sha256 = JAVA8_SHA256,
            fileName = "jdk8-android-arm64-20261203-release.tar.xz",
            status = RuntimeStatus.READY
        ),
        16 to placeholder(16),
        17 to placeholder(17),
        21 to placeholder(21)
    )

    private fun placeholder(major: Int) = RuntimePackage(
        javaMajor = major,
        platform = PLATFORM,
        architecture = ARCHITECTURE,
        archiveType = ArchiveType.ZIP,
        downloadUrl = null,
        sha256 = null,
        fileName = null,
        status = RuntimeStatus.NOT_CONFIGURED
    )

    fun supportedJavaVersions(): List<Int> =
        packages.keys.sorted()

    fun getPackage(javaMajor: Int): RuntimePackage =
        packages[javaMajor]
            ?: throw IllegalArgumentException(
                "Unsupported Java version: $javaMajor"
            )

    fun isConfigured(javaMajor: Int): Boolean {
        val pkg = getPackage(javaMajor)
        return pkg.status == RuntimeStatus.READY &&
            isValidPackageMetadata(pkg)
    }

    fun getReadyPackage(javaMajor: Int): RuntimePackage {
        val pkg = getPackage(javaMajor)

        require(pkg.status == RuntimeStatus.READY) {
            "Runtime Java $javaMajor is not configured"
        }

        require(isValidPackageMetadata(pkg)) {
            "Runtime metadata is invalid"
        }

        return pkg
    }

    fun requiredJavaMajor(minecraftVersion: String): Int {
        val match = Regex(
            """^(\d+)\.(\d+)(?:\.(\d+))?.*$"""
        ).matchEntire(minecraftVersion.trim())
            ?: throw IllegalArgumentException(
                "Invalid Minecraft version: $minecraftVersion"
            )

        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].ifBlank { "0" }.toInt()

        require(major == 1) {
            "Unsupported Minecraft version: $minecraftVersion"
        }

        return when {
            minor >= 21 -> 21
            minor == 20 && patch >= 5 -> 21
            minor in 18..20 -> 17
            minor == 17 -> 16
            else -> 8
        }
    }

    private fun isValidPackageMetadata(
        pkg: RuntimePackage
    ): Boolean {
        val url = pkg.downloadUrl ?: return false
        val hash = pkg.sha256 ?: return false
        val name = pkg.fileName ?: return false

        return url.startsWith("https://") &&
            hash.matches(Regex("[a-fA-F0-9]{64}")) &&
            name.matches(Regex("[A-Za-z0-9._-]+")) &&
            pkg.platform == PLATFORM &&
            pkg.architecture == ARCHITECTURE
    }
}

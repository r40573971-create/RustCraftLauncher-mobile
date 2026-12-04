
package dev.rustcraft.launcher

import java.io.File

/**
 * Downloads, verifies, extracts and installs a Java runtime.
 * Must be called from Dispatchers.IO.
 */
class RuntimeInstaller(
    private val runtimeManager: RuntimeManager,
    private val runtimeDownloader: RuntimeDownloader
) {

    fun install(
        javaMajor: Int,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File {
        val pkg = RuntimeCatalog.getReadyPackage(javaMajor)

        return install(
            javaMajor = javaMajor,
            downloadUrl = requireNotNull(pkg.downloadUrl),
            sha256 = requireNotNull(pkg.sha256),
            archiveName = requireNotNull(pkg.fileName),
            onProgress = onProgress
        )
    }

    fun install(
        javaMajor: Int,
        downloadUrl: String,
        sha256: String,
        archiveName: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File {

        require(javaMajor in setOf(8, 16, 17, 21))
        require(downloadUrl.startsWith("https://"))
        require(sha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(archiveName.matches(Regex("[A-Za-z0-9._-]+")))

        val runtimeRoot =
            runtimeManager.prepareRuntimeDirectory(javaMajor)

        val parent = requireNotNull(runtimeRoot.parentFile) {
            "Runtime parent directory unavailable"
        }

        val stagingRoot =
            File(parent, "staging-$javaMajor")
        val extractedRoot =
            File(stagingRoot, "extracted")
        val backup =
            File(parent, "backup-$javaMajor")

        try {
            stagingRoot.deleteRecursively()

            check(stagingRoot.mkdirs()) {
                "Could not create staging directory"
            }

            val download = runtimeDownloader.download(
                url = downloadUrl,
                expectedSha256 = sha256,
                fileName = archiveName,
                onProgress = onProgress
            )

            RuntimeArchiveExtractor.extractArchive(
                archive = download.file,
                destination = extractedRoot
            )

            val candidate = findRuntimeRoot(extractedRoot)
                ?: error("Java runtime not found in archive")

            validateRuntime(candidate)

            backup.deleteRecursively()

            if (runtimeRoot.exists()) {
                check(runtimeRoot.renameTo(backup)) {
                    "Could not backup previous runtime"
                }
            }

            if (!candidate.renameTo(runtimeRoot)) {
                if (backup.exists()) {
                    backup.renameTo(runtimeRoot)
                }
                error("Could not finalize runtime installation")
            }

            File(runtimeRoot, ".installed").writeText(sha256)

            backup.deleteRecursively()

            return runtimeRoot

        } catch (e: Exception) {
            throw IllegalStateException(
                "Runtime installation failed: ${e.message}",
                e
            )
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    private fun findRuntimeRoot(directory: File): File? {
        if (hasJavaExecutable(directory)) {
            return directory
        }

        val children = directory.listFiles()
            ?.filter { it.isDirectory }
            ?: return null

        for (child in children) {
            val result = findRuntimeRoot(child)
            if (result != null) return result
        }

        return null
    }

    private fun hasJavaExecutable(directory: File): Boolean {
        return File(directory, "bin/java").isFile
    }

    private fun validateRuntime(directory: File) {
        val java = File(directory, "bin/java")

        require(directory.isDirectory && java.isFile) {
            "Java executable not found"
        }

        check(java.setExecutable(true, false) || java.canExecute()) {
            "Could not mark Java executable"
        }
    }
}

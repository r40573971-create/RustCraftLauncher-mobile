
package dev.rustcraft.launcher

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Installs a runtime described by RuntimeCatalog.
 * Must be called from Dispatchers.IO.
 */
class JavaRuntimeInstaller(runtimesRoot: File) {

    private val root = runtimesRoot

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    fun install(
        javaMajor: Int,
        onProgress: (DownloadProgress) -> Unit
    ): File {
        val pkg = try {
            RuntimeCatalog.getReadyPackage(javaMajor)
        } catch (e: IllegalArgumentException) {
            throw IOException(
                e.message ?: "Java $javaMajor не настроена"
            )
        }

        cancelled = false

        val fileName = requireNotNull(pkg.fileName)
        val url = requireNotNull(pkg.downloadUrl)
        val expectedHash = requireNotNull(pkg.sha256).lowercase()

        if (!root.exists() && !root.mkdirs()) {
            throw IOException("Не удалось создать папку runtimes")
        }

        val base = root.canonicalFile
        val finalDir = File(base, "java-$javaMajor")
        val tempDir = File(base, "java-$javaMajor.tmp")
        val backupDir = File(base, "java-$javaMajor.backup")
        val archive = File(base, "download-$javaMajor-$fileName")

        tempDir.deleteRecursively()
        archive.delete()

        try {
            download(
                url = url,
                destination = archive,
                base = base,
                expectedHash = expectedHash,
                onProgress = onProgress
            )

            checkCancelled()

            onProgress(
                DownloadProgress(
                    0, 0, 0, 0, "Распаковка Java…"
                )
            )

            RuntimeArchiveExtractor.extractArchive(
                archive,
                tempDir
            )

            checkCancelled()

            val runtimeRoot = findRuntimeRoot(tempDir)
                ?: throw IOException(
                    "В архиве не найден bin/java"
                )

            validateRuntime(runtimeRoot)

            markExecutable(runtimeRoot)

            val javaExecutable = File(runtimeRoot, "bin/java")

            if (!javaExecutable.canExecute()) {
                throw IOException(
                    "Не удалось подготовить исполняемый файл Java"
                )
            }

            File(runtimeRoot, ".installed").writeText(
                expectedHash
            )

            // Preserve the previous runtime until the new one
            // has been extracted and validated.
            backupDir.deleteRecursively()

            if (finalDir.exists()) {
                if (!finalDir.renameTo(backupDir)) {
                    throw IOException(
                        "Не удалось сохранить предыдущую Java"
                    )
                }
            }

            if (!runtimeRoot.renameTo(finalDir)) {
                if (backupDir.exists()) {
                    backupDir.renameTo(finalDir)
                }

                throw IOException(
                    "Не удалось завершить установку Java"
                )
            }

            backupDir.deleteRecursively()

            return finalDir

        } catch (e: Exception) {
            if (!finalDir.exists() && backupDir.exists()) {
                backupDir.renameTo(finalDir)
            }

            throw IOException(
                "Ошибка установки Java $javaMajor: ${e.message}",
                e
            )

        } finally {
            archive.delete()
            tempDir.deleteRecursively()
        }
    }

    private fun download(
        url: String,
        destination: File,
        base: File,
        expectedHash: String,
        onProgress: (DownloadProgress) -> Unit
    ) {
        require(url.startsWith("https://"))

        val connection =
            URL(url).openConnection() as HttpURLConnection

        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true

        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException(
                    "HTTP ${connection.responseCode}"
                )
            }

            val total = connection.contentLengthLong
                .coerceAtLeast(0L)

            if (total > 0 && base.usableSpace < total * 3) {
                throw IOException(
                    "Недостаточно свободного места для установки Java"
                )
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReport = 0L

            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)

                    while (true) {
                        checkCancelled()

                        val count = input.read(buffer)
                        if (count < 0) break

                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)

                        downloaded += count

                        val now = System.currentTimeMillis()

                        if (now - lastReport >= 400) {
                            lastReport = now

                            onProgress(
                                DownloadProgress(
                                    0,
                                    1,
                                    downloaded,
                                    total,
                                    "Скачивание Java…"
                                )
                            )
                        }
                    }
                }
            }

            val actualHash = digest.digest()
                .joinToString("") { "%02x".format(it) }

            if (!actualHash.equals(expectedHash, true)) {
                destination.delete()

                throw SecurityException(
                    "SHA-256 архива Java не совпадает"
                )
            }

            onProgress(
                DownloadProgress(
                    0,
                    1,
                    downloaded,
                    total,
                    "Проверка SHA-256 завершена"
                )
            )

        } finally {
            connection.disconnect()
        }
    }

    private fun findRuntimeRoot(directory: File): File? {
        if (File(directory, "bin/java").isFile) {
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

    private fun validateRuntime(directory: File) {
        val java = File(directory, "bin/java")
        val release = File(directory, "release")

        if (!directory.isDirectory || !java.isFile) {
            throw IOException(
                "Архив не содержит корректную Java"
            )
        }

        if (!release.isFile) {
            throw IOException(
                "В архиве отсутствует файл release"
            )
        }
    }

    private fun markExecutable(runtimeRoot: File) {
        val bin = File(runtimeRoot, "bin")

        bin.listFiles()?.forEach { file ->
            if (file.isFile) {
                file.setExecutable(true, false)
            }
        }

        val java = File(bin, "java")

        if (!java.setExecutable(true, false) && !java.canExecute()) {
            throw IOException(
                "Не удалось установить права на bin/java"
            )
        }
    }

    private fun checkCancelled() {
        if (cancelled) {
            throw DownloadCancelled()
        }
    }
}

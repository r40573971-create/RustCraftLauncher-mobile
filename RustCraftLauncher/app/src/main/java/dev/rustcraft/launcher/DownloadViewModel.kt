
package dev.rustcraft.launcher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class DownloadUiState(
    val progress: DownloadProgress? = null,
    val status: String = "",
    val running: Boolean = false
)

class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(DownloadUiState())
    val state: StateFlow<DownloadUiState> = _state.asStateFlow()

    @Volatile private var downloader: GameDownloader? = null
    @Volatile private var runtimeInstaller: JavaRuntimeInstaller? = null

    fun start(versionUrl: String, fabricLoaderVersion: String? = null) {
        if (_state.value.running) return

        val app = getApplication<Application>()
        val game = GameDownloader(File(app.filesDir, "minecraft"))
        val runtimeRoot = File(app.filesDir, "runtimes")
        downloader = game
        _state.value = DownloadUiState(running = true)

        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    game.download(versionUrl, fabricLoaderVersion) { update ->
                        _state.value = _state.value.copy(progress = update)
                    }
                }

                _state.value = _state.value.copy(
                    progress = null,
                    status = "Minecraft установлен. Проверка Java ${result.javaMajor}…"
                )

                withContext(Dispatchers.IO) {
                    val installedRuntime = File(runtimeRoot, "java-${result.javaMajor}")
                    val javaExecutable = File(installedRuntime, "bin/java")
                    val releaseFile = File(installedRuntime, "release")

                    if (!javaExecutable.isFile || !releaseFile.isFile) {
                        val installer = JavaRuntimeInstaller(runtimeRoot)
                        runtimeInstaller = installer
                        installer.install(result.javaMajor) { update ->
                            _state.value = _state.value.copy(
                                progress = update.copy(
                                    message = "Java ${result.javaMajor}: ${update.message}"
                                )
                            )
                        }
                    }
                }

                _state.value = DownloadUiState(
                    status = "Готово: ${result.id}. Java ${result.javaMajor} готова."
                )
            } catch (_: DownloadCancelled) {
                _state.value = DownloadUiState(status = "Отменено")
            } catch (e: Exception) {
                _state.value = DownloadUiState(
                    status = "Ошибка: ${e.message ?: "неизвестная ошибка"}"
                )
            } finally {
                downloader = null
                runtimeInstaller = null
            }
        }
    }

    fun cancel() {
        downloader?.cancel()
        runtimeInstaller?.cancel()
    }
}

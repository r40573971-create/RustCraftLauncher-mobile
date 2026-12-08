
package dev.rustcraft.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val MANIFEST_URL =
    "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
private const val MANIFEST_PREFS = "minecraft_manifest_cache"
private const val MANIFEST_CACHE_KEY = "manifest_json"

private data class VersionInfo(
    val id: String,
    val url: String,
    val kind: String = "release"
)

private val FALLBACK_VERSIONS = listOf(
    "1.21.8", "1.21.7", "1.21.6", "1.21.5", "1.21.4",
    "1.21.3", "1.21.1", "1.21",
    "1.20.6", "1.20.4", "1.20.2", "1.20.1", "1.20",
    "1.19.4", "1.19.3", "1.19.2", "1.19",
    "1.18.2", "1.18.1", "1.18",
    "1.17.1", "1.17",
    "1.16.5", "1.16.4", "1.16.1",
    "1.15.2", "1.14.4", "1.13.2", "1.12.2",
    "1.8.9", "1.7.10"
)

private fun parseWithRust(
    json: String,
    includeSnapshots: Boolean
): List<VersionInfo>? {
    val response = JSONObject(
        RustBridge.parseVersions(json, includeSnapshots)
    )

    if (!response.optBoolean("ok")) return null

    val array = response.getJSONArray("versions")

    return List(array.length()) { index ->
        val item = array.getJSONObject(index)

        VersionInfo(
            item.getString("id"),
            item.getString("url"),
            item.optString("kind", "release")
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RustCraftApp()
        }
    }
}

@Composable
private fun RustCraftApp() {
    val context = LocalContext.current
    val nativeStatus = remember { RustBridge.status() }

    val profileStore = remember {
        ProfileStore(
            java.io.File(context.filesDir, "profiles.json")
        )
    }

    val profileLoad = remember {
        profileStore.load()
    }

    var activeProfile by remember {
        mutableStateOf(profileLoad.profiles.firstOrNull())
    }

    var selectedVersion by rememberSaveable {
        mutableStateOf(
            activeProfile?.minecraftVersion ?: "1.21.8"
        )
    }

    var selectedLoader by rememberSaveable {
        mutableStateOf(
            activeProfile?.loader ?: "Vanilla"
        )
    }

    var showInstallDialog by rememberSaveable {
        mutableStateOf(false)
    }

    var showModsDialog by rememberSaveable {
        mutableStateOf(false)
    }

    var installFilter by rememberSaveable {
        mutableStateOf("Release")
    }

    var installLoader by rememberSaveable {
        mutableStateOf("Vanilla")
    }

    var manifestJson by remember {
        mutableStateOf<String?>(null)
    }

    var loadFailed by remember {
        mutableStateOf(false)
    }

    val performanceSummary = remember(selectedVersion) {
        runCatching {
            when (
                val result = LaunchPreparation.prepare(
                    context,
                    selectedVersion
                )
            ) {
                is LaunchPreparation.Result.Ready -> PerformanceSummary(
                    recommendedRamMb = result.launch.heapMb,
                    jvmArgs = result.launch.jvmArguments,
                    problems = result.launch.warnings
                )

                is LaunchPreparation.Result.Rejected -> PerformanceSummary(
                    recommendedRamMb = null,
                    jvmArgs = emptyList(),
                    problems = result.errors + result.warnings
                )
            }
        }.getOrElse {
            PerformanceSummary(
                recommendedRamMb = null,
                jvmArgs = emptyList(),
                problems = listOf(
                    it.message ?: "Ошибка подготовки профиля"
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences(
            MANIFEST_PREFS,
            android.content.Context.MODE_PRIVATE
        )

        manifestJson = prefs.getString(
            MANIFEST_CACHE_KEY,
            null
        )

        try {
            val fresh = withContext(Dispatchers.IO) {
                httpGetText(MANIFEST_URL)
            }

            manifestJson = fresh

            prefs.edit()
                .putString(MANIFEST_CACHE_KEY, fresh)
                .apply()

            loadFailed = false
        } catch (_: Exception) {
            loadFailed = manifestJson == null
        }
    }

    val rustVersions: List<VersionInfo>? =
        remember(manifestJson) {
            val json = manifestJson

            if (json != null && RustBridge.isLoaded) {
                runCatching {
                    parseWithRust(json, true)
                }.getOrNull()
            } else {
                null
            }
        }

    val versionIds =
        rustVersions?.map { it.id } ?: FALLBACK_VERSIONS

    val allManifestVersions = remember(manifestJson) {
        runCatching {
            val array = JSONObject(
                manifestJson ?: "{}"
            ).optJSONArray("versions")

            if (array == null) {
                emptyList()
            } else {
                List(array.length()) { i ->
                    val item = array.getJSONObject(i)

                    VersionInfo(
                        item.getString("id"),
                        item.getString("url"),
                        item.optString("type", "release")
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    val installVersions = when (installFilter) {
        "Snapshot" ->
            allManifestVersions.filter {
                it.kind == "snapshot"
            }

        "Old Beta" ->
            allManifestVersions.filter {
                it.kind == "old_beta"
            }

        "Old Alpha" ->
            allManifestVersions.filter {
                it.kind == "old_alpha"
            }

        else ->
            allManifestVersions.filter {
                it.kind == "release"
            }
    }

    val installVersionIds =
        installVersions.map { it.id }.ifEmpty {
            versionIds
        }

    val selectedUrl =
        rustVersions?.firstOrNull {
            it.id == selectedVersion
        }?.url

    val installVersionUrl =
        installVersions.firstOrNull {
            it.id == selectedVersion
        }?.url
            ?: allManifestVersions.firstOrNull {
                it.id == selectedVersion
            }?.url
            ?: selectedUrl

    MaterialTheme(
        colorScheme = darkColorScheme()
    ) {
        Scaffold { padding ->

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                item {
                    Text(
                        "VORTEX LAUNCHER",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Text(
                        "Minecraft Java launcher · Android",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    ProfilesCard(
                        currentVersion = selectedVersion,
                        currentLoader = selectedLoader,
                        onSelect = { profile ->
                            activeProfile = profile
                            selectedVersion = profile.minecraftVersion
                            selectedLoader = profile.loader
                        }
                    )
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor =
                                MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                "Активный профиль",
                                style = MaterialTheme.typography.titleMedium
                            )

                            if (activeProfile == null) {
                                Text("Профиль не выбран")
                            } else {
                                Text(
                                    activeProfile!!.id,
                                    style = MaterialTheme.typography.titleLarge
                                )

                                Text(
                                    "${activeProfile!!.minecraftVersion} · " +
                                        activeProfile!!.loader
                                )

                                Text(
                                    "Java ${activeProfile!!.javaMajor} · " +
                                        "${activeProfile!!.memoryMb} МБ RAM · " +
                                        "${activeProfile!!.renderDistance} чанков"
                                )
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = {
                            showInstallDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(
                            vertical = 18.dp
                        )
                    ) {
                        Text(
                            "Скачать",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = {
                            showModsDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(
                            vertical = 16.dp
                        )
                    ) {
                        Text("Моды")
                    }

                    Text(
                        "Управление модами для " +
                            "$selectedVersion · $selectedLoader",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (loadFailed) {
                    item {
                        Text(
                            "Не удалось обновить список версий. " +
                                "Показаны сохранённые версии, если они есть."
                        )
                    }
                }

                item {
                    Card {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Устройство",
                                style = MaterialTheme.typography.titleLarge
                            )

                            Text("ARM64 · Android")
                            Text("Native core: $nativeStatus")
                        }
                    }
                }

                item {
                    PerformanceCard(
                        minecraftVersion = selectedVersion,
                        loader = selectedLoader,
                        summary = performanceSummary
                    )
                }

                item {
                    Button(
                        onClick = { },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = false
                    ) {
                        Text(
                            "Запуск — следующий этап разработки"
                        )
                    }

                    Text(
                        "Выбор профиля подключён. Реальный запуск " +
                            "игры пока не реализован.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showModsDialog) {
            ModManagerDialog(
                minecraftVersion = selectedVersion,
                loader = selectedLoader.lowercase(),
                onDismiss = {
                    showModsDialog = false
                }
            )
        }

        if (showInstallDialog) {
            InstallDialog(
                versions = installVersionIds,
                selectedVersion = selectedVersion,
                selectedLoader = installLoader,
                filter = installFilter,
                versionUrl = installVersionUrl,

                onVersionChange = {
                    selectedVersion = it
                },

                onLoaderChange = {
                    installLoader = it
                },

                onFilterChange = { type ->
                    installFilter = type

                    val kind = when (type) {
                        "Snapshot" -> "snapshot"
                        "Old Beta" -> "old_beta"
                        "Old Alpha" -> "old_alpha"
                        else -> "release"
                    }

                    allManifestVersions
                        .firstOrNull {
                            it.kind == kind
                        }
                        ?.let {
                            selectedVersion = it.id
                        }
                },

                onDismiss = {
                    showInstallDialog = false
                }
            )
        }
    }
}

@Composable
private fun InstallDialog(
    versions: List<String>,
    selectedVersion: String,
    selectedLoader: String,
    filter: String,
    versionUrl: String?,
    onVersionChange: (String) -> Unit,
    onLoaderChange: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    var fabricVersions by remember {
        mutableStateOf<List<FabricLoaderVersion>>(emptyList())
    }

    var selectedFabricVersion by rememberSaveable {
        mutableStateOf("")
    }

    var fabricLoading by remember {
        mutableStateOf(false)
    }

    var fabricError by remember {
        mutableStateOf("")
    }

    LaunchedEffect(selectedVersion, selectedLoader) {
        if (selectedLoader == "Fabric") {

            val cached = withContext(Dispatchers.IO) {
                FabricMeta.getCachedLoaderVersions(
                    context,
                    selectedVersion
                )
            }

            fabricVersions = cached

            selectedFabricVersion =
                cached.firstOrNull()?.version ?: ""

            fabricLoading = true
            fabricError = ""

            try {
                val fresh = withContext(Dispatchers.IO) {
                    FabricMeta.refreshLoaderVersions(
                        context,
                        selectedVersion
                    )
                }

                fabricVersions = fresh

                if (selectedFabricVersion.isBlank()) {
                    selectedFabricVersion =
                        fresh.firstOrNull()?.version ?: ""
                }


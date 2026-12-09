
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
private const val ACTIVE_PROFILE_PREFS = "vortex_active_profile"
private const val ACTIVE_PROFILE_KEY = "active_profile_id"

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

    val activeProfilePrefs = remember {
        context.getSharedPreferences(
            ACTIVE_PROFILE_PREFS,
            android.content.Context.MODE_PRIVATE
        )
    }

    var activeProfile by remember {
        mutableStateOf<Profile?>(null)
    }

    var selectedVersion by rememberSaveable {
        mutableStateOf("1.21.8")
    }

    var selectedLoader by rememberSaveable {
        mutableStateOf("Vanilla")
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

    var profileLoadMessage by remember {
        mutableStateOf("")
    }

    // Восстановление активного профиля при запуске.
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            profileStore.load()
        }

        profileLoadMessage = result.error ?: ""

        val savedId = activeProfilePrefs.getString(
            ACTIVE_PROFILE_KEY,
            null
        )

        val selected = result.profiles.firstOrNull {
            it.id == savedId
        } ?: result.profiles.firstOrNull()

        activeProfile = selected

        if (selected != null) {
            selectedVersion = selected.minecraftVersion
            selectedLoader = selected.loader

            activeProfilePrefs.edit()
                .putString(ACTIVE_PROFILE_KEY, selected.id)
                .apply()
        } else {
            activeProfilePrefs.edit()
                .remove(ACTIVE_PROFILE_KEY)
                .apply()
        }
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

    // Загрузка и кэширование списка версий Minecraft.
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

                            activeProfilePrefs.edit()
                                .putString(
                                    ACTIVE_PROFILE_KEY,
                                    profile.id
                                )
                                .apply()
                        }
                    )
                }

                // Карточка активного профиля.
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
                                Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "АКТИВНЫЙ ПРОФИЛЬ",
                                style = MaterialTheme.typography.labelLarge
                            )

                            val profile = activeProfile

                            if (profile == null) {
                                Text("Создай профиль и нажми «Выбрать».")
                            } else {
                                Text(
                                    profile.id,
                                    style = MaterialTheme.typography.titleLarge
                                )

                                Text(
                                    "${profile.minecraftVersion} · ${profile.loader}"
                                )

                                Text("Java ${profile.javaMajor}")
                                Text("RAM: ${profile.memoryMb} МБ")
                                Text(
                                    "Прорисовка: ${profile.renderDistance} чанков"
                                )
                            }

                            if (profileLoadMessage.isNotBlank()) {
                                Text(
                                    profileLoadMessage,
                                    style = MaterialTheme.typography.bodySmall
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
                        contentPadding = PaddingValues(vertical = 18.dp)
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
                        contentPadding = PaddingValues(vertical = 16.dp)
                    ) {
                        Text("Моды")
                    }

                    Text(
                        "Управление модами для $selectedVersion · $selectedLoader",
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
                        Text("Запуск — следующий этап разработки")
                    }

                    Text(
                        "Сейчас можно скачать файлы игры. " +
                            "Реальный запуск ещё не подключён.",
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

                if (fresh.isEmpty()) {
                    fabricError =
                        "Совместимые версии Fabric не найдены"
                }
            } catch (e: Exception) {
                if (cached.isEmpty()) {
                    fabricError =
                        e.message ?: "Не удалось получить версии Fabric"
                }
            } finally {
                fabricLoading = false
            }
        } else {
            fabricVersions = emptyList()
            selectedFabricVersion = ""
            fabricError = ""
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .padding(horizontal = 14.dp),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Vortex Launcher",
                                style = MaterialTheme.typography.titleLarge
                            )

                            Text(
                                "Загрузки",
                                style = MaterialTheme.typography.headlineMedium
                            )

                            Text(
                                "Создай новую игровую установку",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        TextButton(
                            onClick = onDismiss
                        ) {
                            Text("Закрыть")
                        }
                    }
                }

                item {
                    Text(
                        "Версия Minecraft",
                        style = MaterialTheme.typography.titleMedium
                    )

                    var expanded by remember {
                        mutableStateOf(false)
                    }

                    Box {
                        OutlinedButton(
                            onClick = {
                                expanded = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                selectedVersion,
                                modifier = Modifier.weight(1f)
                            )

                            Text("⌄")
                        }

                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = {
                                expanded = false
                            }
                        ) {
                            versions.take(100).forEach { version ->
                                DropdownMenuItem(
                                    text = {
                                        Text(version)
                                    },
                                    onClick = {
                                        onVersionChange(version)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(
                            rememberScrollState()
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Release",
                            "Snapshot",
                            "Old Beta",
                            "Old Alpha"
                        ).forEach { type ->
                            FilterChip(
                                selected = filter == type,
                                onClick = {
                                    onFilterChange(type)
                                },
                                label = {
                                    Text(type)
                                }
                            )
                        }
                    }
                }

                item {
                    Text(
                        "Тип установки",
                        style = MaterialTheme.typography.titleLarge
                    )
                }

                item {
                    val loaders = listOf(
                        "Vanilla",
                        "Forge",
                        "NeoForge",
                        "Fabric",
                        "Quilt"
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        loaders.chunked(2).forEach { rowLoaders ->
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(8.dp)
                            ) {
                                rowLoaders.forEach { loader ->
                                    val description = when (loader) {
                                        "Vanilla" -> "Без модов"
                                        "Forge" -> "Моды Forge"
                                        "NeoForge" -> "Моды NeoForge"
                                        "Fabric" -> "Моды Fabric"
                                        else -> "Моды Quilt"
                                    }

                                    Card(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            onLoaderChange(loader)
                                        },
                                        border = androidx.compose.foundation.BorderStroke(
                                            if (selectedLoader == loader) {
                                                2.dp
                                            } else {
                                                1.dp
                                            },
                                            if (selectedLoader == loader) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            }
                                        ),
                                        colors = CardDefaults.cardColors(
                                            containerColor =
                                                if (selectedLoader == loader) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surface
                                                }
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp)
                                        ) {
                                            Text(
                                                loader,
                                                style = MaterialTheme.typography.titleLarge
                                            )

                                            Text(
                                                description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (rowLoaders.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Версия загрузчика",
                        style = MaterialTheme.typography.titleMedium
                    )

                    when {
                        selectedLoader == "Vanilla" -> {
                            Text("Не требуется")
                        }

                        selectedLoader == "Fabric" &&
                            fabricLoading &&
                            fabricVersions.isEmpty() -> {
                            CircularProgressIndicator()
                            Text("Загружаем совместимые версии Fabric…")
                        }

                        selectedLoader == "Fabric" &&
                            fabricError.isNotEmpty() &&
                            fabricVersions.isEmpty() -> {
                            Text(
                                fabricError,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        selectedLoader == "Fabric" &&
                            fabricVersions.isNotEmpty() -> {
                            var expanded by remember {
                                mutableStateOf(false)
                            }

                            Box {
                                OutlinedButton(
                                    onClick = {
                                        expanded = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        selectedFabricVersion.ifEmpty {
                                            "Выбери версию"
                                        },
                                        modifier = Modifier.weight(1f)
                                    )

                                    Text("⌄")
                                }

                                DropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = {
                                        expanded = false
                                    }
                                ) {
                                    fabricVersions.forEach { version ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    version.version +
                                                        if (version.stable) {
                                                            " · Stable"
                                                        } else {
                                                            ""
                                                        }
                                                )
                                            },
                                            onClick = {
                                                selectedFabricVersion =
                                                    version.version
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            if (fabricLoading) {
                                Text(
                                    "Проверяем обновления…",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        else -> {
                            Text(
                                "Каталог этого загрузчика добавим следующим этапом."
                            )
                        }
                    }
                }

                item {
                    if (
                        selectedLoader == "Vanilla" ||
                        selectedLoader == "Fabric"
                    ) {
                        DownloadCard(
                            versionId = selectedVersion,
                            versionUrl = versionUrl,
                            fabricLoaderVersion =
                                selectedFabricVersion.takeIf {
                                    selectedLoader == "Fabric"
                                },
                            showCard = false,
                            buttonLabel =
                                if (selectedLoader == "Fabric") {
                                    "Установить Fabric"
                                } else {
                                    "Скачать и установить"
                                }
                        )
                    } else {
                        Text(
                            "Выбор $selectedLoader доступен. " +
                                "Установка этого загрузчика будет добавлена " +
                                "следующим этапом; сейчас скачивание доступно " +
                                "для Vanilla и Fabric.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Скачать и установить")
                        }
                    }
                }
            }
        }
    }
}

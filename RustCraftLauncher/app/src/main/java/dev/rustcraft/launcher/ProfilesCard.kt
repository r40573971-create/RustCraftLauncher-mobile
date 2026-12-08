
package dev.rustcraft.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID

@Composable
fun ProfilesCard(
    currentVersion: String,
    currentLoader: String,
    onSelect: (Profile) -> Unit
) {
    val context = LocalContext.current
    val store = remember {
        ProfileStore(File(context.filesDir, "profiles.json"))
    }

    val initial = remember { store.load() }
    var profiles by remember { mutableStateOf(initial.profiles) }
    var message by remember { mutableStateOf(initial.error ?: "") }

    var name by remember { mutableStateOf("") }
    var memory by remember { mutableStateOf(4096f) }
    var renderDistance by remember { mutableStateOf(12f) }

    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var editingName by remember { mutableStateOf("") }

    fun saveProfile(profile: Profile) {
        val result = store.upsert(profile)
        profiles = result.profiles
        message = result.error ?: "Профиль сохранён"
    }

    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Игровые профили", style = MaterialTheme.typography.titleLarge)

            if (profiles.isEmpty()) {
                Text(
                    "Пока нет профилей. Создай первый ниже.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            profiles.forEach { profile ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(profile.id, style = MaterialTheme.typography.titleMedium)

                        Text(
                            "${profile.minecraftVersion} · ${profile.loader}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            "Java ${profile.javaMajor} · ${profile.memoryMb} МБ RAM · " +
                                "${profile.renderDistance} чанков",
                            style = MaterialTheme.typography.bodySmall
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onSelect(profile) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Выбрать")
                            }

                            OutlinedButton(
                                onClick = {
                                    editingProfile = profile
                                    editingName = profile.id
                                }
                            ) {
                                Text("Имя")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val copy = profile.copy(
                                        id = "${profile.id}-copy-${UUID.randomUUID().toString().take(4)}"
                                    )
                                    saveProfile(copy)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Дублировать")
                            }

                            TextButton(
                                onClick = {
                                    val result = store.delete(profile.id)
                                    profiles = result.profiles
                                    message = result.error ?: "Профиль удалён"
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Удалить")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Text("Создать профиль", style = MaterialTheme.typography.titleMedium)
            Text(
                "Версия: $currentVersion · Загрузчик: $currentLoader",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Название профиля") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Память: ${memory.toInt()} МБ")
            Slider(
                value = memory,
                onValueChange = { memory = it },
                valueRange = 1024f..8192f,
                steps = 13
            )

            Text("Дальность прорисовки: ${renderDistance.toInt()} чанков")
            Slider(
                value = renderDistance,
                onValueChange = { renderDistance = it },
                valueRange = 2f..32f,
                steps = 29
            )

            Button(
                enabled = RustBridge.isLoaded && name.isNotBlank(),
                onClick = {
                    val profile = Profile(
                        id = name.trim(),
                        minecraftVersion = currentVersion,
                        loader = currentLoader,
                        loaderVersion = null,
                        javaMajor = RustBridge.suggestJava(currentVersion),
                        memoryMb = memory.toInt(),
                        renderDistance = renderDistance.toInt()
                    )
                    saveProfile(profile)
                    name = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Создать профиль")
            }

            if (message.isNotBlank()) {
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (editingProfile != null) {
        AlertDialog(
            onDismissRequest = { editingProfile = null },
            title = { Text("Переименовать профиль") },
            text = {
                OutlinedTextField(
                    value = editingName,
                    onValueChange = { editingName = it },
                    label = { Text("Новое имя") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val old = editingProfile!!
                        val newName = editingName.trim()

                        if (newName.isNotBlank() &&
                            profiles.none { it.id == newName && it.id != old.id }
                        ) {
                            store.delete(old.id)
                            saveProfile(old.copy(id = newName))
                        } else {
                            message = "Имя пустое или уже используется"
                        }

                        editingProfile = null
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingProfile = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

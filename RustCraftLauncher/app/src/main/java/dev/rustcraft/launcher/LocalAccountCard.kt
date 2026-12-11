package dev.rustcraft.launcher

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File

private const val ACCOUNT_PREFS = "vortex_local_account"
private const val ACCOUNT_NICK_KEY = "nickname"

@Composable
fun LocalAccountCard() {
    val context = LocalContext.current

    val prefs = remember {
        context.getSharedPreferences(
            ACCOUNT_PREFS,
            android.content.Context.MODE_PRIVATE
        )
    }

    val avatarFile = remember {
        File(context.filesDir, "local_account_avatar.jpg")
    }

    var nickname by remember {
        mutableStateOf(
            prefs.getString(ACCOUNT_NICK_KEY, "") ?: ""
        )
    }

    var savedNickname by remember {
        mutableStateOf(nickname)
    }

    var avatarVersion by remember {
        mutableIntStateOf(0)
    }

    var message by remember {
        mutableStateOf("")
    }

    val avatarBitmap = remember(avatarVersion) {
        if (avatarFile.exists()) {
            runCatching {
                BitmapFactory.decodeFile(avatarFile.absolutePath)
                    ?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    avatarFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                avatarVersion++
                message = "Фотография сохранена"
            } catch (e: Exception) {
                message = "Не удалось сохранить фотографию"
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Мой профиль",
                style = MaterialTheme.typography.titleLarge
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (avatarBitmap != null) {
                    Image(
                        bitmap = avatarBitmap,
                        contentDescription = "Аватар игрока",
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Surface(
                        modifier = Modifier.size(88.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Box(
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "👤",
                                style = MaterialTheme.typography.headlineLarge
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        savedNickname.ifBlank { "Игрок Vortex" },
                        style = MaterialTheme.typography.titleMedium
                    )

                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }
                    ) {
                        Text("Выбрать фотографию")
                    }
                }
            }

            OutlinedTextField(
                value = nickname,
                onValueChange = {
                    nickname = it
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text("Никнейм игрока")
                },
                singleLine = true
            )

            Button(
                onClick = {
                    val cleanName = nickname.trim()

                    if (cleanName.isBlank()) {
                        message = "Введи никнейм"
                    } else if (cleanName.length > 16) {
                        message = "Максимум 16 символов"
                    } else {
                        prefs.edit()
                            .putString(ACCOUNT_NICK_KEY, cleanName)
                            .apply()

                        nickname = cleanName
                        savedNickname = cleanName
                        message = "Профиль сохранён"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Сохранить профиль")
            }

            if (message.isNotBlank()) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                "Локальный аккаунт · Без Microsoft",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}


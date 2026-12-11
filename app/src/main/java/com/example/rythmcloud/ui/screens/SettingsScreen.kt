package com.example.rythmcloud.ui.screens

import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.example.rythmcloud.data.auth.User

@Composable
fun SettingsScreen(
    user: User,
    isSaving: Boolean,
    isUploadingAvatar: Boolean,
    errorMessage: String?,
    avatarErrorMessage: String?,
    onBack: () -> Unit,
    onSaveDisplayName: (String?) -> Unit,
    onSelectAvatar: (Uri) -> Unit,
    onLogout: () -> Unit
) {
    var displayName by remember(user.id) { mutableStateOf(user.displayName.orEmpty()) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri -> uri?.let(onSelectAvatar) }
    )

    LaunchedEffect(user.displayName) {
        displayName = user.displayName.orEmpty()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (user.avatarUrl.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = "Profile picture placeholder",
                    modifier = Modifier.size(112.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
            } else {
                AndroidView(
                    modifier = Modifier
                        .size(112.dp)
                        .clip(CircleShape),
                    factory = { context ->
                        ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                        }
                    },
                    update = { imageView ->
                        Glide.with(imageView.context)
                            .load(user.avatarUrl)
                            .circleCrop()
                            .into(imageView)
                    }
                )
            }
        }
        TextButton(
            onClick = { imagePicker.launch("image/*") },
            enabled = !isSaving && !isUploadingAvatar,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            if (isUploadingAvatar) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Text("  Uploading photo...")
            } else {
                Text(if (user.avatarUrl.isNullOrBlank()) "Add profile photo" else "Change profile photo")
            }
        }
        avatarErrorMessage?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }

        Spacer(Modifier.height(24.dp))
        Text("Email", style = MaterialTheme.typography.labelLarge)
        Text(user.email, style = MaterialTheme.typography.bodyLarge)

        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Display name") },
            singleLine = true,
            enabled = !isSaving && !isUploadingAvatar,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
        }

        Button(
            onClick = { onSaveDisplayName(displayName.trim().ifBlank { null }) },
            enabled = !isSaving && !isUploadingAvatar,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isSaving) {
                CircularProgressIndicator()
            } else {
                Text("Save changes")
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onLogout,
            enabled = !isSaving && !isUploadingAvatar,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Log out")
        }

        Spacer(Modifier.height(32.dp))
        Text(
            text = "Account deletion will be available in a future update.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package com.example.rythmcloud.data.auth

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import com.example.rythmcloud.data.remote.RetrofitInstance
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class AuthRepository(
    private val tokenStore: TokenStore,
    private val context: Context
) {
    private val api = RetrofitInstance.authApi

    suspend fun register(
        email: String,
        password: String,
        displayName: String?
    ): Result<User> = runCatching {
        api.register(RegisterRequest(email, password, displayName)).also {
            tokenStore.saveSession(it)
        }.user
    }

    suspend fun login(email: String, password: String): Result<User> = runCatching {
        api.login(LoginRequest(email, password)).also {
            tokenStore.saveSession(it)
        }.user
    }

    suspend fun restoreSession(): Result<User> = runCatching {
        if (tokenStore.accessToken == null) {
            error("No saved session")
        }

        api.getCurrentUser().user
    }

    suspend fun updateDisplayName(displayName: String?): Result<User> = runCatching {
        api.updateCurrentUser(UpdateProfileRequest(displayName)).user
    }

    suspend fun uploadAvatar(uri: Uri): Result<User> = runCatching {
        val contentResolver = context.contentResolver
        val mimeType = contentResolver.getType(uri)
            ?: error("Unable to determine the selected image type")
        val extension = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> error("Choose a JPEG, PNG, or WebP image")
        }
        val imageBytes = contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var totalBytes = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                totalBytes += count
                require(totalBytes <= MAX_AVATAR_SIZE_BYTES) {
                    "Profile image must be 10 MB or smaller"
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("Unable to read the selected image")

        require(imageBytes.isNotEmpty()) { "Selected image is empty" }
        val requestBody = imageBytes.toRequestBody(mimeType.toMediaTypeOrNull())
        val imagePart = MultipartBody.Part.createFormData(
            "image",
            "avatar.$extension",
            requestBody
        )
        api.uploadAvatar(imagePart).user
    }

    fun logout() {
        tokenStore.clear()
    }

    suspend fun logoutRemotely() {
        tokenStore.refreshToken?.let {
            runCatching { api.logout(RefreshRequest(it)) }
        }
        tokenStore.clear()
    }

    private companion object {
        const val MAX_AVATAR_SIZE_BYTES = 10 * 1024 * 1024
    }
}

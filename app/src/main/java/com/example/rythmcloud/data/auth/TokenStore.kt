package com.example.rythmcloud.data.auth

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class TokenStore(
    context: Context,
    preferencesName: String = "auth_session"
) {
    private val preferences = EncryptedSharedPreferences.create(
        context,
        preferencesName,
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    val accessToken: String?
        get() = preferences.getString(KEY_ACCESS_TOKEN, null)

    val refreshToken: String?
        get() = preferences.getString(KEY_REFRESH_TOKEN, null)

    val userId: String?
        get() = preferences.getString(KEY_USER_ID, null)

    @Synchronized
    fun saveSession(response: AuthResponse) {
        persistSession(response)
    }

    @Synchronized
    fun saveSessionIfCurrentSession(
        expectedUserId: String,
        expectedRefreshToken: String,
        response: AuthResponse
    ): Boolean {
        if (
            userId != expectedUserId ||
            refreshToken != expectedRefreshToken ||
            response.user.id != expectedUserId
        ) return false
        persistSession(response)
        return true
    }

    @Synchronized
    fun clearIfCurrentSession(
        expectedUserId: String,
        expectedRefreshToken: String
    ): Boolean {
        if (userId != expectedUserId || refreshToken != expectedRefreshToken) return false
        clear()
        return true
    }

    private fun persistSession(response: AuthResponse) {
        preferences.edit()
            .putString(KEY_ACCESS_TOKEN, response.accessToken)
            .putString(KEY_REFRESH_TOKEN, response.refreshToken)
            .putString(KEY_USER_ID, response.user.id)
            .putString(KEY_EMAIL, response.user.email)
            .putString(KEY_ROLE, response.user.role)
            .apply()
    }

    @Synchronized
    fun clear() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_USER_ID = "user_id"
        const val KEY_EMAIL = "email"
        const val KEY_ROLE = "role"
    }
}

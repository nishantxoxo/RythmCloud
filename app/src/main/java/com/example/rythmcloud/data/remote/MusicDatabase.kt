package com.example.rythmcloud.data.remote

import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.entities.Song
import kotlinx.coroutines.CancellationException
import timber.log.Timber


//TODO implemment pagination later
class MusicDatabase(
    private val offlineLibraryRepository: OfflineLibraryRepository
) {
    private val api = RetrofitInstance.api

    suspend fun getAllSongs(): List<Song> {
        return try {
            val catalogSongs = api.getAllSongs()
            offlineLibraryRepository.cacheSongs(catalogSongs)
            catalogSongs
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val cachedSongs = offlineLibraryRepository.getCachedSongs()
            if (cachedSongs.isEmpty()) {
                Timber.e(error, "Unable to load catalog and no local cache is available")
            } else {
                Timber.w(error, "Unable to refresh catalog; showing cached songs")
            }
            cachedSongs
        }
    }

    suspend fun searchSongs(query: String): List<Song> {
        return try {
            val searchResults = api.getAllSongs(query)
            offlineLibraryRepository.cacheSongs(searchResults)
            searchResults
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val normalizedQuery = query.trim()
            val cachedSongs = offlineLibraryRepository.getCachedSongs()
            if (cachedSongs.isEmpty()) throw error
            cachedSongs.filter { song ->
                song.title.contains(normalizedQuery, ignoreCase = true) ||
                    song.subtitle.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }
}
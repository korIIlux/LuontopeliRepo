package com.example.luontopeli.repository

import com.example.luontopeli.data.local.dao.NatureSpotDao
import com.example.luontopeli.data.local.entity.NatureSpot
import com.example.luontopeli.remote.firebase.AuthManager
import com.example.luontopeli.remote.firebase.FirestoreManager
import com.example.luontopeli.remote.firebase.StorageManager
import kotlinx.coroutines.flow.Flow
import android.util.Log


class NatureSpotRepository(
    private val dao: NatureSpotDao,
    private val firestoreManager: FirestoreManager,
    private val storageManager: StorageManager,
    private val authManager: AuthManager
) {
    companion object {
        private const val TAG = "NatureSpotRepository"
    }

    val allSpots: Flow<List<NatureSpot>> = dao.getAllSpots()

    suspend fun insertSpot(spot: NatureSpot) {
        val spotWithUser = spot.copy(userId = authManager.currentUserId)

        dao.insert(spotWithUser.copy(synced = false))

        syncSpotToFirebase(spotWithUser)
    }

    private suspend fun syncSpotToFirebase(spot: NatureSpot) {
        try {
            val firebaseImageUrl = spot.imageLocalPath?.let { localPath ->
                storageManager.uploadImage(localPath, spot.id).getOrNull()
            }

            val spotWithUrl = spot.copy(imageFirebaseUrl = firebaseImageUrl)
            firestoreManager.saveSpot(spotWithUrl).getOrThrow()

            dao.markSynced(spot.id, firebaseImageUrl)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to sync nature spot ${spot.id}", e)
        }
    }

    suspend fun syncPendingSpots() {
        val unsyncedSpots = dao.getUnsyncedSpots()
        unsyncedSpots.forEach { spot ->
            syncSpotToFirebase(spot)
        }
    }
}

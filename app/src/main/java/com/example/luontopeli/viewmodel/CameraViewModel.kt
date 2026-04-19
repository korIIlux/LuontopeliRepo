package com.example.luontopeli.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager as AndroidLocationManager
import android.net.Uri
import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.luontopeli.data.local.AppDatabase
import com.example.luontopeli.data.local.entity.NatureSpot
import com.example.luontopeli.ml.ClassificationResult
import com.example.luontopeli.ml.PlantClassifier
import com.example.luontopeli.remote.firebase.AuthManager
import com.example.luontopeli.remote.firebase.FirestoreManager
import com.example.luontopeli.remote.firebase.StorageManager
import com.example.luontopeli.repository.NatureSpotRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "CameraViewModel"
    }

    private val db = AppDatabase.getDatabase(application)

    private val repository = NatureSpotRepository(
        dao = db.natureSpotDao(),
        firestoreManager = FirestoreManager(),
        storageManager = StorageManager(),
        authManager = AuthManager()
    )

    private val classifier = PlantClassifier()

    private val _capturedImagePath = MutableStateFlow<String?>(null)
    val capturedImagePath: StateFlow<String?> = _capturedImagePath.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _classificationResult = MutableStateFlow<ClassificationResult?>(null)
    val classificationResult: StateFlow<ClassificationResult?> = _classificationResult.asStateFlow()

    fun takePhoto(context: Context, imageCapture: ImageCapture) {
        _isLoading.value = true

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val outputDir = File(context.filesDir, "nature_photos").also { it.mkdirs() }
        val outputFile = File(outputDir, "IMG_${timestamp}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    _capturedImagePath.value = outputFile.absolutePath

                    viewModelScope.launch {
                        try {
                            val uri = Uri.fromFile(outputFile)
                            _classificationResult.value = classifier.classify(uri, context)
                        } catch (e: Exception) {
                            _classificationResult.value =
                                ClassificationResult.Error(e.message ?: "Unknown recognition error")
                        } finally {
                            _isLoading.value = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed", exception)
                    _classificationResult.value =
                        ClassificationResult.Error(exception.message ?: "Photo capture failed")
                    _isLoading.value = false
                }
            }
        )
    }

    fun clearCapturedImage() {
        _capturedImagePath.value = null
        _classificationResult.value = null
    }

    fun saveCurrentSpot() {
        val imagePath = _capturedImagePath.value ?: return

        viewModelScope.launch {
            val result = _classificationResult.value
            val location = getLastKnownLocation(getApplication())

            val spot = NatureSpot(
                name = when (result) {
                    is ClassificationResult.Success -> result.label
                    else -> "Nature Spot"
                },
                latitude = location?.first ?: 0.0,
                longitude = location?.second ?: 0.0,
                imageLocalPath = imagePath,
                plantLabel = (result as? ClassificationResult.Success)?.label,
                confidence = (result as? ClassificationResult.Success)?.confidence
            )

            repository.insertSpot(spot)
            clearCapturedImage()
        }
    }

    private fun getLastKnownLocation(context: Context): Pair<Double, Double>? {
        val hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val hasCoarseLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFineLocation && !hasCoarseLocation) {
            return null
        }

        return try {
            val locationManager =
                context.getSystemService(Context.LOCATION_SERVICE) as AndroidLocationManager
            val gps = locationManager.getLastKnownLocation(AndroidLocationManager.GPS_PROVIDER)
            val network = locationManager.getLastKnownLocation(AndroidLocationManager.NETWORK_PROVIDER)
            val best = listOfNotNull(gps, network).maxByOrNull { it.time }
            best?.let { it.latitude to it.longitude }
        } catch (e: SecurityException) {
            Log.w(TAG, "Location permission missing while saving spot", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get last known location", e)
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        classifier.close()
    }
}


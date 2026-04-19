package com.example.luontopeli.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.luontopeli.remote.firebase.AuthManager
import com.example.luontopeli.remote.firebase.FirestoreManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ProfileViewModel(
    private val authManager: AuthManager = AuthManager(),
    private val firestoreManager: FirestoreManager = FirestoreManager()
) : ViewModel() {

    private val _currentUser = MutableStateFlow<FirebaseUser?>(FirebaseAuth.getInstance().currentUser)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val _totalSpots = MutableStateFlow(0)
    val totalSpots: StateFlow<Int> = _totalSpots.asStateFlow()

    init {
        loadUser()
    }

    private fun loadUser() {
        val user = FirebaseAuth.getInstance().currentUser
        _currentUser.value = user

        if (user != null) {
            observeUserSpots(user.uid)
        }
    }

    private fun observeUserSpots(userId: String) {
        viewModelScope.launch {
            firestoreManager.getUserSpots(userId).collect { spots ->
                _totalSpots.value = spots.size
            }
        }
    }

    fun signInAnonymously() {
        viewModelScope.launch {
            val result = authManager.signInAnonymously()
            result.onSuccess {
                loadUser()
            }
        }
    }

    fun signOut() {
        authManager.signOut()
        _currentUser.value = null
        _totalSpots.value = 0
    }
}
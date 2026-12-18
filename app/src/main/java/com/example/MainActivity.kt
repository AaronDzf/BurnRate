package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.di.AppContainer
import com.example.data.firebase.configureAppCheck
import com.example.domain.model.AccountType
import com.example.ui.auth.AccountRolePromptScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.cockpit.MapCockpitScreen
import com.example.ui.theme.FuelLensTheme
import com.example.viewmodel.FuelLensViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Initialize Firebase App Check BEFORE setContent / ViewModels / Gemini calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            FuelLensTheme {
                BurnRateAppRoot()
            }
        }
    }
}

private sealed interface AccountTypeSlot {
    data object Loading : AccountTypeSlot
    data class Loaded(val accountType: AccountType?) : AccountTypeSlot
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
private fun BurnRateAppRoot(
    isDemoMode: Boolean = BuildConfig.IS_DEMO_MODE
) {
    val appContext = LocalContext.current.applicationContext
    val container = remember(appContext) { AppContainer(appContext) }
    val scope = rememberCoroutineScope()

    val currentUser: FirebaseUser? = if (isDemoMode) {
        null
    } else {
        val auth = remember { Firebase.auth }
        val authState by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
        authState
    }
    val user = if (isDemoMode) null else currentUser
    val accountSlot by remember(container) {
        container.preferencesDataStore.selectedAccountType.map { AccountTypeSlot.Loaded(it) }
    }.collectAsStateWithLifecycle(initialValue = AccountTypeSlot.Loading)

    var continueAsGuest by remember { mutableStateOf(false) }
    var isPickingAccountRole by remember { mutableStateOf(false) }

    LaunchedEffect(user) {
        if (user != null) {
            continueAsGuest = false
        }
    }

    when (val slot = accountSlot) {
        AccountTypeSlot.Loading -> {
            // Brief blank frame while reading persisted role choice from DataStore
        }
        is AccountTypeSlot.Loaded -> {
            val savedRole = slot.accountType
            if (savedRole == null || isPickingAccountRole) {
                AccountRolePromptScreen(
                    onSelectAccountType = { chosen ->
                        isPickingAccountRole = false
                        scope.launch {
                            container.preferencesDataStore.saveAccountType(chosen)
                        }
                    }
                )
            } else if (user == null && !continueAsGuest) {
                AuthScreen(
                    accountType = savedRole,
                    isDemoMode = isDemoMode,
                    onChangeAccountType = { isPickingAccountRole = true },
                    onAuthSuccess = { },
                    onContinueAsGuest = { continueAsGuest = true }
                )
            } else {
                val uid = if (isDemoMode) null else user?.uid
                val sessionKey = uid ?: "guest"
                key(sessionKey) {
                    val viewModel: FuelLensViewModel = viewModel(
                        key = sessionKey,
                        factory = viewModelFactory {
                            initializer {
                                FuelLensViewModel(container = container, currentUserId = uid)
                            }
                        }
                    )
                    MapCockpitScreen(viewModel = viewModel)
                }
            }
        }
    }
}

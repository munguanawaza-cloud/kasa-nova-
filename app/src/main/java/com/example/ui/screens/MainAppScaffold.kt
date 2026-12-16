package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.AuthScreen
import com.example.auth.hasGoogleSignInConfig
import com.example.auth.onGoogleSignInClicked
import com.example.auth.safeAuthStateFlow
import com.example.auth.signOutUser
import com.example.data.local.CurrencyCode
import com.example.scan.ProductRef
import com.example.scan.ScanReportScreen
import com.example.ui.AppLanguage
import com.example.ui.ArabicStrings
import com.example.ui.FrenchStrings
import com.example.ui.KasaViewModel
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.KasaNovaTheme
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.ToastTextOnDark
import com.example.ui.theme.UsdEmerald
import com.example.ui.theme.UsdEmeraldDark
import com.example.ui.theme.kasaAmbientBackgroundBrush
import androidx.compose.ui.text.style.TextAlign
import com.example.auth.AuthSessionState
import com.example.auth.safeAuthSessionFlow
import kotlinx.coroutines.delay

object KasaRoutes {
    const val ROUTE_DASHBOARD = "dashboard"
    const val ROUTE_NEW_SALE = "new_sale"
    const val ROUTE_INVENTORY = "inventory"
    const val ROUTE_COLLECTIONS = "collections"
    const val ROUTE_CRM = "crm"
    const val ROUTE_CASH_VAULT = "cash_vault"
    const val ROUTE_CHAT = "chat"
    const val ROUTE_AI = "ai_assistant"
    const val ROUTE_CASH_FLOW = "cash_flow"
    const val ROUTE_LEAD_FINDER = "lead_finder"
    const val ROUTE_AUTH = "auth"
    const val ROUTE_SCAN_REPORT = "scan_report"
    const val ROUTE_FLEET = "fleet_tracking"
    const val ROUTE_REMINDERS = "reminders"
    const val ROUTE_WAITING_LIST = "waiting_list"
}

@Composable
fun AppNavigation(
    kasaViewModel: KasaViewModel = viewModel()
) {
    val context = LocalContext.current
    val credentialManager = remember(context) {
        runCatching { CredentialManager.create(context) }.getOrNull()
    }
    val hasGoogleConfig = remember(context) { hasGoogleSignInConfig(context) }
    val authFlow = remember(context) { safeAuthSessionFlow(context) }
    val authSession by authFlow.collectAsStateWithLifecycle(initialValue = AuthSessionState.Loading)
    val state by kasaViewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(authSession) {
        when (authSession) {
            is AuthSessionState.Authenticated -> kasaViewModel.refreshAfterSignIn()
            AuthSessionState.Unauthenticated -> kasaViewModel.onSignedOut()
            AuthSessionState.Loading -> Unit
        }
    }

    KasaAuthGate(
        authSession = authSession,
        isDarkTheme = state.isDarkTheme,
        language = state.language,
        authenticatedContent = { authenticated ->
            androidx.compose.runtime.key(authenticated.uid) {
                MainAppScaffold(
                    showAuthAction = hasGoogleConfig,
                    isSignedIn = true,
                    onSignIn = {
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                kasaViewModel.refreshAfterSignIn()
                            },
                            onAuthError = { err ->
                                kasaViewModel.showBanner(err)
                            },
                            scope = scope
                        )
                    },
                    onSignOut = {
                        signOutUser(
                            context = context,
                            credentialManager = credentialManager,
                            scope = scope,
                            onSignOutComplete = {
                                kasaViewModel.onSignedOut()
                            }
                        )
                    },
                    kasaViewModel = kasaViewModel
                )
            }
        },
        unauthenticatedContent = {
            AuthScreen(
                onAuthSuccess = {
                    kasaViewModel.refreshAfterSignIn()
                }
            )
        }
    )
}

@Composable
fun KasaAuthGate(
    authSession: AuthSessionState,
    isDarkTheme: Boolean = true,
    language: AppLanguage = AppLanguage.AR,
    authenticatedContent: @Composable (AuthSessionState.Authenticated) -> Unit,
    unauthenticatedContent: @Composable () -> Unit
) {
    val strings = if (language == AppLanguage.AR) ArabicStrings else FrenchStrings
    val layoutDir = if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
    KasaNovaTheme(darkTheme = isDarkTheme) {
        CompositionLocalProvider(
            LocalKasaStrings provides strings,
            LocalLayoutDirection provides layoutDir
        ) {
            when (authSession) {
                AuthSessionState.Loading -> {
                    AuthLoadingView(isDarkTheme = isDarkTheme, isArabic = language == AppLanguage.AR)
                }
                AuthSessionState.Unauthenticated -> {
                    unauthenticatedContent()
                }
                is AuthSessionState.Authenticated -> {
                    authenticatedContent(authSession)
                }
            }
        }
    }
}

@Composable
fun AuthLoadingView(
    isDarkTheme: Boolean = true,
    isArabic: Boolean = true
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(kasaAmbientBackgroundBrush(isDarkTheme))
            .testTag("auth_loading_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            CircularProgressIndicator(color = SovereignGold)
            Text(
                text = if (isArabic) "جارٍ التحقق من الجلسة..." else "Vérification de la session...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScaffold(
    showAuthAction: Boolean = false,
    isSignedIn: Boolean = false,
    onSignIn: () -> Unit = {},
    onSignOut: () -> Unit,
    kasaViewModel: KasaViewModel = viewModel()
) {
    val state by kasaViewModel.uiState.collectAsStateWithLifecycle()
    val strings = if (state.language == AppLanguage.AR) ArabicStrings else FrenchStrings
    val layoutDir = if (state.language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: KasaRoutes.ROUTE_DASHBOARD
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        kasaViewModel.clearBanner()
    }

    LaunchedEffect(state.greenToastMessage) {
        if (state.greenToastMessage != null) {
            delay(4200L)
            kasaViewModel.clearGreenToast()
        }
    }

    val isDashboard = currentRoute == KasaRoutes.ROUTE_DASHBOARD

    KasaNovaTheme(darkTheme = state.isDarkTheme) {
        CompositionLocalProvider(
            LocalKasaStrings provides strings,
            LocalLayoutDirection provides layoutDir
        ) {
            val pendingClaims = state.userClaims
            if (state.isRefreshingClaims && pendingClaims == null) {
                AuthLoadingView(isDarkTheme = state.isDarkTheme, isArabic = state.language == AppLanguage.AR)
            } else if (pendingClaims == null || state.isPendingApproval || pendingClaims.isPendingApproval) {
                val effectiveClaims = pendingClaims ?: com.example.auth.UserClaims(isPendingApproval = true)
                WaitingForApprovalScreen(
                    claims = effectiveClaims,
                    onRefreshClaims = kasaViewModel::refreshUserClaims,
                    onSignOut = onSignOut,
                    isRefreshing = state.isRefreshingClaims,
                    myAccessRequest = state.myAccessRequest,
                    defaultShopId = state.defaultShopIdInput,
                    isSubmittingRequest = state.isSubmittingAccessRequest,
                    onSubmitAccessRequest = kasaViewModel::submitAccessRequest,
                    onRefreshRequestStatus = kasaViewModel::refreshMyAccessRequest
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(kasaAmbientBackgroundBrush(state.isDarkTheme))
                ) {
                    val useRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                titleContentColor = SovereignGold
                            ),
                            navigationIcon = {
                                if (!isDashboard) {
                                    IconButton(
                                        onClick = { navController.popBackStack() },
                                        modifier = Modifier.testTag("top_back_button")
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Back",
                                            tint = SovereignGold
                                        )
                                    }
                                }
                            },
                            title = {
                                val isCloudSynced = state.isFirebaseAvailable &&
                                    (state.isCloudSignedIn || isSignedIn) &&
                                    state.isOnline
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            kasaViewModel.refreshCloudStatus()
                                            if (isCloudSynced) {
                                                kasaViewModel.syncToCloud()
                                            } else {
                                                kasaViewModel.showBanner(strings.modeLocalOnlyDetail)
                                            }
                                        }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = if (isCloudSynced) {
                                                strings.modeCloudSyncedDetail
                                            } else {
                                                strings.modeLocalOnlyDetail
                                            }
                                        }
                                        .testTag("sync_mode_indicator")
                                ) {
                                    Text(
                                        text = strings.appTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = SovereignGold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SyncModeIndicatorPill(
                                            isCloudSynced = isCloudSynced,
                                            isSyncing = state.isSyncing,
                                            isDarkTheme = state.isDarkTheme,
                                            label = when {
                                                state.isSyncing -> strings.modeSyncing
                                                isCloudSynced -> strings.modeCloudSynced
                                                else -> strings.modeLocalOnly
                                            }
                                        )
                                        val roleBadge = when {
                                            state.isCloudSignedIn && state.userClaims?.isOwner == true -> "OWNER"
                                            state.isCloudSignedIn && state.userClaims?.isAgent == true -> "AGENT"
                                            else -> "LOCAL"
                                        }
                                        Surface(
                                            color = SovereignGold.copy(alpha = 0.16f),
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.45f))
                                        ) {
                                            Text(
                                                text = roleBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SovereignGold,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { kasaViewModel.toggleTheme() },
                                    modifier = Modifier.testTag("toggle_theme_button")
                                ) {
                                    Icon(
                                        imageVector = if (state.isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                        contentDescription = strings.themeToggleLabel,
                                        tint = SovereignGold
                                    )
                                }
                                TextButton(
                                    onClick = { kasaViewModel.toggleLanguage() },
                                    modifier = Modifier.testTag("toggle_language_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Translate,
                                        contentDescription = "Switch Language",
                                        tint = SovereignGold
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (state.language == AppLanguage.FR) "AR" else "FR",
                                        color = SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (showAuthAction) {
                                    if (isSignedIn) {
                                        IconButton(
                                            onClick = onSignOut,
                                            modifier = Modifier.testTag("sign_out_button")
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.Logout,
                                                contentDescription = "Sign Out",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    } else {
                                        TextButton(
                                            onClick = onSignIn,
                                            modifier = Modifier.testTag("google_sign_in_top_button")
                                        ) {
                                            Text(
                                                text = "Sync Login",
                                                color = SovereignGold,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            val items = listOf(
                                Triple(KasaRoutes.ROUTE_DASHBOARD, strings.navHome, Icons.Filled.Dashboard),
                                Triple(KasaRoutes.ROUTE_NEW_SALE, strings.navSales, Icons.Filled.AddShoppingCart),
                                Triple(KasaRoutes.ROUTE_COLLECTIONS, strings.navCollections, Icons.Filled.Payments),
                                Triple(KasaRoutes.ROUTE_INVENTORY, strings.navStock, Icons.Filled.Inventory2),
                                Triple(KasaRoutes.ROUTE_AI, strings.navAi, Icons.Filled.AutoAwesome)
                            )
                            items.forEach { (route, label, icon) ->
                                NavigationBarItem(
                                    selected = currentRoute == route,
                                    onClick = {
                                        navController.navigate(route) {
                                            popUpTo(KasaRoutes.ROUTE_DASHBOARD) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            val items = listOf(
                                Triple(KasaRoutes.ROUTE_DASHBOARD, strings.navHome, Icons.Filled.Dashboard),
                                Triple(KasaRoutes.ROUTE_NEW_SALE, strings.navSales, Icons.Filled.AddShoppingCart),
                                Triple(KasaRoutes.ROUTE_COLLECTIONS, strings.navCollections, Icons.Filled.Payments),
                                Triple(KasaRoutes.ROUTE_INVENTORY, strings.navStock, Icons.Filled.Inventory2),
                                Triple(KasaRoutes.ROUTE_AI, strings.navAi, Icons.Filled.AutoAwesome)
                            )
                            items.forEach { (route, label, icon) ->
                                NavigationRailItem(
                                    selected = currentRoute == route,
                                    onClick = {
                                        navController.navigate(route) {
                                            popUpTo(KasaRoutes.ROUTE_DASHBOARD) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = KasaRoutes.ROUTE_DASHBOARD
                        ) {
                            composable(KasaRoutes.ROUTE_DASHBOARD) {
                                OwnerDashboardScreen(
                                    state = state,
                                    onSyncNow = kasaViewModel::syncToCloud,
                                    onSeedSampleData = kasaViewModel::seedSampleData,
                                    onAddExpense = kasaViewModel::addExpense,
                                    onConfirmCashDropOtp = kasaViewModel::confirmCashDropOtp,
                                    onNavigateInventory = { navController.navigate(KasaRoutes.ROUTE_INVENTORY) },
                                    onNavigateCrm = { navController.navigate(KasaRoutes.ROUTE_CRM) },
                                    onNavigateNewSale = { navController.navigate(KasaRoutes.ROUTE_NEW_SALE) },
                                    onNavigateCollections = { navController.navigate(KasaRoutes.ROUTE_COLLECTIONS) },
                                    onNavigateCashVault = { navController.navigate(KasaRoutes.ROUTE_CASH_VAULT) },
                                    onNavigateChat = { navController.navigate(KasaRoutes.ROUTE_CHAT) },
                                    onNavigateAi = { navController.navigate(KasaRoutes.ROUTE_AI) },
                                    onNavigateCashFlow = { navController.navigate(KasaRoutes.ROUTE_CASH_FLOW) },
                                    onNavigateLeadFinder = { navController.navigate(KasaRoutes.ROUTE_LEAD_FINDER) },
                                    onNavigateAuth = { navController.navigate(KasaRoutes.ROUTE_AUTH) },
                                    onNavigateScanReport = { navController.navigate(KasaRoutes.ROUTE_SCAN_REPORT) },
                                    onNavigateFleet = { navController.navigate(KasaRoutes.ROUTE_FLEET) },
                                    onNavigateReminders = { navController.navigate(KasaRoutes.ROUTE_REMINDERS) },
                                    onNavigateWaitingList = { navController.navigate(KasaRoutes.ROUTE_WAITING_LIST) },
                                    onToggleWorkShift = kasaViewModel::toggleWorkShift,
                                    onRecordExchange = { fromCurr, amt, rate, note ->
                                        kasaViewModel.recordCurrencyExchange(fromCurr, amt, rate, note)
                                    },
                                    onRefreshErrorLogs = kasaViewModel::refreshErrorLogs,
                                    onClearErrorLogs = kasaViewModel::clearErrorLogs,
                                    onShowMessage = kasaViewModel::showBanner
                                )
                            }
                            composable(KasaRoutes.ROUTE_CASH_FLOW) {
                                DashboardScreen(
                                    kasaState = state,
                                    onRecordExchange = { fromCurr, amt, rate, note ->
                                        kasaViewModel.recordCurrencyExchange(fromCurr, amt, rate, note)
                                    },
                                    onShowMessage = kasaViewModel::showBanner,
                                    onNavigateScanReport = { navController.navigate(KasaRoutes.ROUTE_SCAN_REPORT) }
                                )
                            }
                            composable(KasaRoutes.ROUTE_LEAD_FINDER) {
                                AiLeadFinderScreen(
                                    state = state,
                                    onSearchLeads = kasaViewModel::searchHighIntentLeads,
                                    onGenerateSwahiliPitch = kasaViewModel::generateSwahiliPitchForLead,
                                    onSavePotentialLead = kasaViewModel::savePotentialLead
                                )
                            }
                            composable(KasaRoutes.ROUTE_NEW_SALE) {
                                NewSaleScreen(
                                    state = state,
                                    onCreateSale = { customer, product, quantity, saleType, currency, paidAmount, dueDaysAhead, signaturePath, isGiveawayEntry, installmentCount, onSuccess, onError, intervalDays ->
                                        kasaViewModel.createSale(
                                            customer = customer,
                                            product = product,
                                            quantity = quantity,
                                            saleType = saleType,
                                            currency = currency,
                                            paidAmountInput = paidAmount,
                                            dueDaysAhead = dueDaysAhead,
                                            signaturePath = signaturePath,
                                            isGiveawayEntry = isGiveawayEntry,
                                            installmentCount = installmentCount,
                                            onSuccess = onSuccess,
                                            onError = onError,
                                            installmentIntervalDays = intervalDays
                                        )
                                    },
                                    onCancelSale = { saleId, reason ->
                                        kasaViewModel.cancelSale(saleId, reason)
                                    },
                                    onNavigateScanReport = { navController.navigate(KasaRoutes.ROUTE_SCAN_REPORT) }
                                )
                            }
                            composable(KasaRoutes.ROUTE_INVENTORY) {
                                InventoryScreen(
                                    state = state,
                                    onSaveProduct = kasaViewModel::saveProduct,
                                    onAdjustStock = kasaViewModel::adjustStock,
                                    onSaveSupplierDebt = kasaViewModel::saveSupplierDebt,
                                    onPaySupplierDebt = kasaViewModel::paySupplierDebt
                                )
                            }
                            composable(KasaRoutes.ROUTE_COLLECTIONS) {
                                CollectionsScreen(
                                    state = state,
                                    onReceivePayment = { sale, amount, channel, onSuccess, onError ->
                                        kasaViewModel.receiveInstallmentPayment(sale, amount, channel, onSuccess, onError)
                                    },
                                    onNavigateReminders = { navController.navigate(KasaRoutes.ROUTE_REMINDERS) },
                                    onRescheduleInstallment = { scheduleId, newDueMillis, reason ->
                                        kasaViewModel.rescheduleInstallment(scheduleId, newDueMillis, reason)
                                    }
                                )
                            }
                            composable(KasaRoutes.ROUTE_REMINDERS) {
                                RemindersScreen(
                                    state = state,
                                    onRefreshWhatsAppStatus = kasaViewModel::refreshWhatsAppStatus,
                                    onRunScanNow = kasaViewModel::runReminderScanNow,
                                    onMarkSentManual = kasaViewModel::markReminderSentManual,
                                    onRetryApi = kasaViewModel::retryReminderApi
                                )
                            }
                            composable(KasaRoutes.ROUTE_CRM) {
                                CrmScreen(
                                    state = state,
                                    onSaveCustomer = kasaViewModel::saveCustomer
                                )
                            }
                            composable(KasaRoutes.ROUTE_CASH_VAULT) {
                                CashVaultScreen(
                                    state = state,
                                    onCreateCashDrop = kasaViewModel::createCashDrop,
                                    onConfirmCashDropOtp = kasaViewModel::confirmCashDropOtp,
                                    onSubmitReconciliation = kasaViewModel::submitCashReconciliation
                                )
                            }
                            composable(KasaRoutes.ROUTE_CHAT) {
                                ChatScreen(
                                    state = state,
                                    onSendMessage = kasaViewModel::sendChatMessage
                                )
                            }

                            composable(KasaRoutes.ROUTE_AI) {
                                AiAssistantScreen(
                                    state = state,
                                    onAnalyzeToday = kasaViewModel::analyzeTodayWithAi,
                                    onRunQuickAction = kasaViewModel::runAiQuickAction,
                                    onAskAi = kasaViewModel::askAi
                                )
                            }
                            composable(KasaRoutes.ROUTE_AUTH) {
                                AuthScreen(
                                    onAuthSuccess = {
                                        kasaViewModel.refreshAfterSignIn()
                                        navController.popBackStack(
                                            KasaRoutes.ROUTE_DASHBOARD,
                                            inclusive = false
                                        )
                                    }
                                )
                            }
                            composable(KasaRoutes.ROUTE_SCAN_REPORT) {
                                val productRefs = remember(state.products) {
                                    state.products.map { ProductRef(it.id, it.name) }
                                }
                                ScanReportScreen(
                                    products = productRefs,
                                    onConfirm = { confirmed ->
                                        kasaViewModel.recordScannedSales(
                                            confirmed = confirmed,
                                            currency = CurrencyCode.USD,
                                            customerId = state.customers.firstOrNull()?.id
                                        ) { recordedCount, _ ->
                                            if (recordedCount > 0) {
                                                navController.popBackStack()
                                            }
                                        }
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable(KasaRoutes.ROUTE_FLEET) {
                                FleetTrackingScreen(
                                    state = state,
                                    onSelectFleetDay = kasaViewModel::setSelectedFleetDayKey,
                                    onSaveVehicle = { name, plate -> kasaViewModel.saveVehicle(name = name, plateNumber = plate) },
                                    onStartTrackedSession = kasaViewModel::startTrackedWorkSession,
                                    onStopTrackedSession = kasaViewModel::stopTrackedWorkSession,
                                    onCheckInVisit = kasaViewModel::checkInCustomerVisit,
                                    onCheckOutVisit = kasaViewModel::checkOutCustomerVisit,
                                    onNavigateNewSale = { navController.navigate(KasaRoutes.ROUTE_NEW_SALE) },
                                    onNavigateCollections = { navController.navigate(KasaRoutes.ROUTE_COLLECTIONS) }
                                )
                            }
                            composable(KasaRoutes.ROUTE_WAITING_LIST) {
                                WaitingListScreen(
                                    state = state,
                                    onResolveRequest = kasaViewModel::resolveAccessRequest,
                                    onAssignRoleByUid = kasaViewModel::assignUserRoleByUid
                                )
                            }
                        }

                        // Green Toast Overlay (e.g. "تم تطبيق خصم السداد المبكر!")
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(16.dp)
                        ) {
                            androidx.compose.animation.AnimatedVisibility(visible = state.greenToastMessage != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(UsdEmeraldDark)
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .testTag("green_toast_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = state.greenToastMessage ?: "",
                                        tint = ToastTextOnDark
                                    )
                                    Text(
                                        text = state.greenToastMessage ?: "",
                                        color = ToastTextOnDark,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
}

@Composable
private fun SyncModeIndicatorPill(
    isCloudSynced: Boolean,
    isSyncing: Boolean,
    isDarkTheme: Boolean,
    label: String
) {
    val activeAccent = if (isCloudSynced) {
        if (isDarkTheme) UsdEmerald else UsdEmeraldDark
    } else {
        if (isDarkTheme) PromiseAmber else Color(0xFF92400E)
    }
    val targetBg = if (isCloudSynced) {
        UsdEmerald.copy(alpha = if (isDarkTheme) 0.16f else 0.14f)
    } else {
        PromiseAmber.copy(alpha = if (isDarkTheme) 0.16f else 0.14f)
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 240),
        label = "sync_mode_bg"
    )
    val animatedBorder by animateColorAsState(
        targetValue = activeAccent.copy(alpha = 0.45f),
        animationSpec = tween(durationMillis = 240),
        label = "sync_mode_border"
    )

    Surface(
        color = animatedBg,
        shape = CircleShape,
        border = BorderStroke(1.dp, animatedBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.5.dp,
                    color = activeAccent
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(activeAccent)
                )
                Icon(
                    imageVector = if (isCloudSynced) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = activeAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

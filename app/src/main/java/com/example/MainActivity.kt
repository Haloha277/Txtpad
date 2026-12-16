package com.example

import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.model.TxtDocument
import com.example.presentation.components.TxtPadBottomBar
import com.example.presentation.components.TxtPadDrawerSheet
import com.example.presentation.navigation.TxtPadRoute
import com.example.presentation.screens.AboutPrivacyScreen
import com.example.presentation.screens.BackupRestoreScreen
import com.example.presentation.screens.DocumentInfoScreen
import com.example.presentation.screens.EditorScreen
import com.example.presentation.screens.ExportScreen
import com.example.presentation.screens.FavoritesScreen
import com.example.presentation.screens.FindReplaceScreen
import com.example.presentation.screens.FolderBrowserScreen
import com.example.presentation.screens.HomeScreen
import com.example.presentation.screens.ImportScreen
import com.example.presentation.screens.LockAuthenticationScreen
import com.example.presentation.screens.LockConfigurationScreen
import com.example.presentation.screens.OnboardingScreen
import com.example.presentation.screens.RecentFilesScreen
import com.example.presentation.screens.SearchResultsScreen
import com.example.presentation.screens.SettingsScreen
import com.example.presentation.screens.SplashScreen
import com.example.presentation.screens.StorageManagementScreen
import com.example.presentation.screens.ThemeCustomizationScreen
import com.example.mcp.RemoteMcpForegroundService
import com.example.presentation.viewmodel.EditorViewModel
import com.example.presentation.viewmodel.MainViewModel
import com.example.ui.theme.TxtPadTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private var externalOpenUriState by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        val appContainer = (application as TxtPadApplication).container
        setContent {
            val mainViewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(
                    repository = appContainer.repository,
                    safStorageManager = appContainer.safStorageManager
                )
            )
            val settings by mainViewModel.settings.collectAsStateWithLifecycle()

            TxtPadTheme(
                themeMode = settings.themeMode,
                accentColor = settings.accentColor,
                fontChoice = settings.fontChoice
            ) {
                TxtPadRootApp(
                    mainViewModel = mainViewModel,
                    appContainer = appContainer,
                    externalIncomingUri = externalOpenUriState,
                    onConsumeIncomingUri = { externalOpenUriState = null },
                    onShareDocument = { doc -> shareDocument(appContainer, mainViewModel, doc) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action == Intent.ACTION_VIEW || action == Intent.ACTION_EDIT) {
            intent.data?.let { uri ->
                externalOpenUriState = uri
            }
        }
    }

    private fun shareDocument(
        appContainer: AppContainer,
        mainViewModel: MainViewModel,
        doc: TxtDocument
    ) {
        kotlinx.coroutines.MainScope().launch {
            val uriResult = appContainer.repository.prepareShareUri(doc.id)
            uriResult.onSuccess { shareUri ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_SUBJECT, doc.fullFileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "Share ${doc.fullFileName}"))
            }.onFailure { err ->
                mainViewModel.showMessage(err.message ?: "Unable to share document")
            }
        }
    }
}

@Composable
private fun TxtPadRootApp(
    mainViewModel: MainViewModel,
    appContainer: AppContainer,
    externalIncomingUri: Uri?,
    onConsumeIncomingUri: () -> Unit,
    onShareDocument: (TxtDocument) -> Unit
) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var notificationPermissionRequested by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Notification permission granted. Tap Pair & connect again."
                else "Permission denied. You can still connect, but Android may hide the service notification."
            )
        }
    }
    fun ensureNotificationPermissionBeforeConnect(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            notificationPermissionRequested
        ) return true
        notificationPermissionRequested = true
        notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        return false
    }

    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val documents by mainViewModel.documents.collectAsStateWithLifecycle()
    val filteredDocuments by mainViewModel.filteredDocuments.collectAsStateWithLifecycle()
    val folders by mainViewModel.folders.collectAsStateWithLifecycle()
    val tags by mainViewModel.tags.collectAsStateWithLifecycle()
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val lockCreds by mainViewModel.lockCredentials.collectAsStateWithLifecycle()
    var mcpRunning by remember { mutableStateOf(appContainer.mcpServer.isRunning()) }
    var mcpEndpoint by remember { mutableStateOf("") }
    var mcpToken by remember { mutableStateOf("") }
    var mcpWriteAccess by remember { mutableStateOf(appContainer.mcpServer.isWriteAccessEnabled()) }
    var remoteGatewayUrl by remember { mutableStateOf("https://txtpad-remote-mcp-production.up.railway.app") }
    var remoteMcpConnected by remember { mutableStateOf(appContainer.remoteMcpRelay.isConnected()) }
    var remoteMcpPaired by remember { mutableStateOf(appContainer.remoteMcpRelay.isPaired()) }

    DisposableEffect(context, appContainer) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != RemoteMcpForegroundService.ACTION_STATUS) return
                remoteMcpConnected = intent.getBooleanExtra(RemoteMcpForegroundService.EXTRA_CONNECTED, false)
                mcpRunning = intent.getBooleanExtra(RemoteMcpForegroundService.EXTRA_LOCAL_RUNNING, false)
                if (mcpRunning) {
                    mcpEndpoint = appContainer.mcpServer.endpoint()
                    mcpToken = appContainer.mcpServer.getAccessToken().orEmpty()
                } else {
                    mcpEndpoint = ""
                    mcpToken = ""
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(RemoteMcpForegroundService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    // SAF Activity Launchers
    var pendingExportDocId by remember { mutableStateOf<String?>(null) }
    var pendingBackupSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val importTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            mainViewModel.importFromUri(uri, uiState.currentFolderId) { imported ->
                navController.navigate(TxtPadRoute.Editor(imported.id))
            }
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val docId = pendingExportDocId
        pendingExportDocId = null
        if (uri != null && docId != null) {
            mainViewModel.exportDocumentToUri(docId, uri)
        }
    }

    val createBackupZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            mainViewModel.exportBackupZip(uri, pendingBackupSelectedIds)
        }
    }

    val openBackupZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            mainViewModel.inspectBackupZip(uri)
        }
    }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            mainViewModel.setDefaultTreeUri(uri)
        }
    }

    // Handle external VIEW/EDIT .txt intent
    LaunchedEffect(externalIncomingUri) {
        if (externalIncomingUri != null) {
            mainViewModel.importFromUri(externalIncomingUri) { imported ->
                navController.navigate(TxtPadRoute.Editor(imported.id))
            }
            onConsumeIncomingUri()
        }
    }

    // Show snackbar messages
    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearMessage()
        }
    }

    fun openDocumentWithSecurityGate(doc: TxtDocument) {
        scope.launch {
            if (doc.isLocked && !appContainer.repository.isAuthSessionValid(settings.autoLockTimeoutSeconds)) {
                navController.navigate(
                    TxtPadRoute.LockAuth(
                        documentId = doc.id,
                        action = TxtPadRoute.LockAuth.ACTION_OPEN_EDITOR
                    )
                )
            } else {
                navController.navigate(TxtPadRoute.Editor(doc.id))
            }
        }
    }

    fun handleRouteKeyNavigation(routeKey: String) {
        when (routeKey) {
            "home" -> navController.navigate(TxtPadRoute.Home) { launchSingleTop = true }
            "recent" -> navController.navigate(TxtPadRoute.Recent) { launchSingleTop = true }
            "favorites" -> navController.navigate(TxtPadRoute.Favorites) { launchSingleTop = true }
            "folders" -> navController.navigate(TxtPadRoute.Folders(null)) { launchSingleTop = true }
            "settings" -> navController.navigate(TxtPadRoute.Settings) { launchSingleTop = true }
            "search" -> navController.navigate(TxtPadRoute.Search)
            "lock_config" -> navController.navigate(TxtPadRoute.LockConfig)
            "backup" -> navController.navigate(TxtPadRoute.BackupRestore)
            "storage" -> navController.navigate(TxtPadRoute.StorageManagement)
            "theme" -> navController.navigate(TxtPadRoute.ThemeCustomization)
            "about" -> navController.navigate(TxtPadRoute.AboutPrivacy)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val bottomRouteKey = when {
        currentDest?.hasRoute<TxtPadRoute.Home>() == true -> "home"
        currentDest?.hasRoute<TxtPadRoute.Recent>() == true -> "recent"
        currentDest?.hasRoute<TxtPadRoute.Favorites>() == true -> "favorites"
        currentDest?.hasRoute<TxtPadRoute.Folders>() == true -> "folders"
        currentDest?.hasRoute<TxtPadRoute.Settings>() == true -> "settings"
        else -> null
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = bottomRouteKey != null,
        drawerContent = {
            TxtPadDrawerSheet(
                totalDocs = documents.size,
                lockedDocs = documents.count { it.isLocked },
                onNavigate = ::handleRouteKeyNavigation,
                onCloseDrawer = { scope.launch { drawerState.close() } }
            )
        }
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (bottomRouteKey != null) {
                    TxtPadBottomBar(
                        currentRouteKey = bottomRouteKey,
                        onNavigate = ::handleRouteKeyNavigation
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding())
            ) {
                NavHost(
                    navController = navController,
                    startDestination = TxtPadRoute.Splash
                ) {
                    composable<TxtPadRoute.Splash> {
                        SplashScreen(
                            onboardingCompleted = settings.onboardingCompleted,
                            onNavigateToOnboarding = {
                                navController.navigate(TxtPadRoute.Onboarding) {
                                    popUpTo(TxtPadRoute.Splash) { inclusive = true }
                                }
                            },
                            onNavigateToHome = {
                                navController.navigate(TxtPadRoute.Home) {
                                    popUpTo(TxtPadRoute.Splash) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable<TxtPadRoute.Onboarding> {
                        OnboardingScreen(
                            onFinish = {
                                mainViewModel.updateSettings { it.copy(onboardingCompleted = true) }
                                navController.navigate(TxtPadRoute.Home) {
                                    popUpTo(TxtPadRoute.Onboarding) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable<TxtPadRoute.Home> {
                        HomeScreen(
                            uiState = uiState,
                            allDocuments = documents,
                            filteredDocuments = filteredDocuments,
                            folders = folders,
                            tags = tags,
                            settings = settings,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onOpenSearch = { navController.navigate(TxtPadRoute.Search) },
                            onSearchQueryChanged = mainViewModel::setSearchQuery,
                            onFilterSelected = mainViewModel::setFilter,
                            onTagSelected = mainViewModel::toggleTagFilter,
                            onFolderQuickSelect = mainViewModel::setCurrentFolder,
                            onToggleDisplayMode = {
                                val next = if (settings.displayMode == com.example.domain.model.DisplayMode.LIST) {
                                    com.example.domain.model.DisplayMode.GRID
                                } else {
                                    com.example.domain.model.DisplayMode.LIST
                                }
                                mainViewModel.setDisplayMode(next)
                            },
                            onSortSelected = mainViewModel::setSortOption,
                            onCreateNewDoc = {
                                mainViewModel.createNewDocument { created ->
                                    navController.navigate(TxtPadRoute.Editor(created.id))
                                }
                            },
                            onCreateFolder = { name -> mainViewModel.createFolder(name) },
                            onImportTxt = { navController.navigate(TxtPadRoute.Import) },
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onToggleFavorite = { mainViewModel.toggleFavorite(it.id) },
                            onRenameDoc = { doc, newName -> mainViewModel.renameDocument(doc.id, newName) },
                            onDuplicateDoc = { mainViewModel.duplicateDocument(it.id) },
                            onMoveDoc = { doc, folderId -> mainViewModel.moveDocument(doc.id, folderId) },
                            onCreateTag = { name -> mainViewModel.createTag(name) },
                            onSaveDocTags = { doc, tagIds -> mainViewModel.setDocumentTags(doc.id, tagIds) },
                            onShareDoc = onShareDocument,
                            onExportDoc = { doc -> navController.navigate(TxtPadRoute.Export(doc.id)) },
                            onToggleLockDoc = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(
                                        TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT)
                                    )
                                } else {
                                    mainViewModel.lockDocument(doc.id) {
                                        mainViewModel.showMessage("Set a security PIN first")
                                        navController.navigate(TxtPadRoute.LockConfig)
                                    }
                                }
                            },
                            onInfoDoc = { doc -> navController.navigate(TxtPadRoute.DocumentInfo(doc.id)) },
                            onDeleteDoc = { doc, ext -> mainViewModel.deleteDocument(doc.id, ext) },
                            onNavigateRoute = ::handleRouteKeyNavigation
                        )
                    }

                    composable<TxtPadRoute.Search> {
                        SearchResultsScreen(
                            query = uiState.searchQuery,
                            selectedTagId = uiState.selectedTagId,
                            allDocuments = documents,
                            tags = tags,
                            folders = folders,
                            onQueryChange = mainViewModel::setSearchQuery,
                            onSelectTag = mainViewModel::toggleTagFilter,
                            onBack = { navController.popBackStack() },
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onToggleFavorite = { mainViewModel.toggleFavorite(it.id) },
                            onRenameDoc = { d, n -> mainViewModel.renameDocument(d.id, n) },
                            onDuplicateDoc = { mainViewModel.duplicateDocument(it.id) },
                            onMoveDoc = { d, f -> mainViewModel.moveDocument(d.id, f) },
                            onCreateTag = { mainViewModel.createTag(it) },
                            onSaveTags = { d, t -> mainViewModel.setDocumentTags(d.id, t) },
                            onShareDoc = onShareDocument,
                            onExportDoc = { navController.navigate(TxtPadRoute.Export(it.id)) },
                            onToggleLock = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT))
                                } else {
                                    mainViewModel.lockDocument(doc.id) { navController.navigate(TxtPadRoute.LockConfig) }
                                }
                            },
                            onInfoDoc = { navController.navigate(TxtPadRoute.DocumentInfo(it.id)) },
                            onDeleteDoc = { d, ext -> mainViewModel.deleteDocument(d.id, ext) },
                            onCreateNew = {
                                mainViewModel.createNewDocument { navController.navigate(TxtPadRoute.Editor(it.id)) }
                            }
                        )
                    }

                    composable<TxtPadRoute.Recent> {
                        RecentFilesScreen(
                            allDocuments = documents,
                            folders = folders,
                            tags = tags,
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onToggleFavorite = { mainViewModel.toggleFavorite(it.id) },
                            onRenameDoc = { d, n -> mainViewModel.renameDocument(d.id, n) },
                            onDuplicateDoc = { mainViewModel.duplicateDocument(it.id) },
                            onMoveDoc = { d, f -> mainViewModel.moveDocument(d.id, f) },
                            onCreateTag = { mainViewModel.createTag(it) },
                            onSaveTags = { d, t -> mainViewModel.setDocumentTags(d.id, t) },
                            onShareDoc = onShareDocument,
                            onExportDoc = { navController.navigate(TxtPadRoute.Export(it.id)) },
                            onToggleLock = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT))
                                } else {
                                    mainViewModel.lockDocument(doc.id) { navController.navigate(TxtPadRoute.LockConfig) }
                                }
                            },
                            onInfoDoc = { navController.navigate(TxtPadRoute.DocumentInfo(it.id)) },
                            onDeleteDoc = { d, ext -> mainViewModel.deleteDocument(d.id, ext) },
                            onCreateNew = { mainViewModel.createNewDocument { navController.navigate(TxtPadRoute.Editor(it.id)) } },
                            onImportTxt = { importTxtLauncher.launch(arrayOf("text/plain", "text/*")) }
                        )
                    }

                    composable<TxtPadRoute.Favorites> {
                        FavoritesScreen(
                            allDocuments = documents,
                            folders = folders,
                            tags = tags,
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onToggleFavorite = { mainViewModel.toggleFavorite(it.id) },
                            onRenameDoc = { d, n -> mainViewModel.renameDocument(d.id, n) },
                            onDuplicateDoc = { mainViewModel.duplicateDocument(it.id) },
                            onMoveDoc = { d, f -> mainViewModel.moveDocument(d.id, f) },
                            onCreateTag = { mainViewModel.createTag(it) },
                            onSaveTags = { d, t -> mainViewModel.setDocumentTags(d.id, t) },
                            onShareDoc = onShareDocument,
                            onExportDoc = { navController.navigate(TxtPadRoute.Export(it.id)) },
                            onToggleLock = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT))
                                } else {
                                    mainViewModel.lockDocument(doc.id) { navController.navigate(TxtPadRoute.LockConfig) }
                                }
                            },
                            onInfoDoc = { navController.navigate(TxtPadRoute.DocumentInfo(it.id)) },
                            onDeleteDoc = { d, ext -> mainViewModel.deleteDocument(d.id, ext) },
                            onCreateNew = { mainViewModel.createNewDocument { navController.navigate(TxtPadRoute.Editor(it.id)) } }
                        )
                    }

                    composable<TxtPadRoute.Folders> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.Folders>()
                        var activeFolderId by remember(route.folderId) { mutableStateOf(route.folderId) }
                        FolderBrowserScreen(
                            currentFolderId = activeFolderId,
                            folders = folders,
                            allDocuments = documents,
                            tags = tags,
                            onSelectFolder = { activeFolderId = it },
                            onCreateFolder = { name, parent -> mainViewModel.createFolder(name, parent) },
                            onRenameFolder = mainViewModel::renameFolder,
                            onDeleteFolder = { fid ->
                                mainViewModel.deleteFolder(fid)
                                if (activeFolderId == fid) activeFolderId = null
                            },
                            onCreateDocInFolder = { fid ->
                                mainViewModel.createNewDocument(folderId = fid) { created ->
                                    navController.navigate(TxtPadRoute.Editor(created.id))
                                }
                            },
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onToggleFavorite = { mainViewModel.toggleFavorite(it.id) },
                            onRenameDoc = { d, n -> mainViewModel.renameDocument(d.id, n) },
                            onDuplicateDoc = { mainViewModel.duplicateDocument(it.id) },
                            onMoveDoc = { d, f -> mainViewModel.moveDocument(d.id, f) },
                            onCreateTag = { mainViewModel.createTag(it) },
                            onSaveTags = { d, t -> mainViewModel.setDocumentTags(d.id, t) },
                            onShareDoc = onShareDocument,
                            onExportDoc = { navController.navigate(TxtPadRoute.Export(it.id)) },
                            onToggleLock = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT))
                                } else {
                                    mainViewModel.lockDocument(doc.id) { navController.navigate(TxtPadRoute.LockConfig) }
                                }
                            },
                            onInfoDoc = { navController.navigate(TxtPadRoute.DocumentInfo(it.id)) },
                            onDeleteDoc = { d, ext -> mainViewModel.deleteDocument(d.id, ext) }
                        )
                    }

                    composable<TxtPadRoute.Editor> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.Editor>()
                        val editorViewModel: EditorViewModel = viewModel(
                            key = "editor_${route.documentId}",
                            factory = EditorViewModel.Factory(route.documentId, appContainer.repository)
                        )
                        val editorState by editorViewModel.uiState.collectAsStateWithLifecycle()
                        val editorSettings by editorViewModel.settings.collectAsStateWithLifecycle()

                        val createSafDocLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.CreateDocument("text/plain")
                        ) { uri ->
                            if (uri != null) {
                                editorViewModel.onExternalDocumentCreated(uri)
                            }
                        }

                        EditorScreen(
                            uiState = editorState,
                            settings = editorSettings,
                            viewModel = editorViewModel,
                            onBack = { navController.popBackStack() },
                            onRequestCreateSafFile = { suggestedName ->
                                createSafDocLauncher.launch(suggestedName)
                            },
                            onShareDoc = {
                                editorState.document?.let(onShareDocument)
                            },
                            onOpenFindReplaceScreen = {
                                navController.navigate(TxtPadRoute.FindReplace(route.documentId))
                            },
                            onOpenDocumentInfo = {
                                navController.navigate(TxtPadRoute.DocumentInfo(route.documentId))
                            },
                            onToggleFavorite = {
                                mainViewModel.toggleFavorite(route.documentId)
                            },
                            onToggleLock = {
                                val doc = editorState.document ?: return@EditorScreen
                                if (doc.isLocked) {
                                    navController.navigate(
                                        TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT)
                                    )
                                } else {
                                    mainViewModel.lockDocument(doc.id) {
                                        mainViewModel.showMessage("Set a PIN before locking documents")
                                        navController.navigate(TxtPadRoute.LockConfig)
                                    }
                                }
                            },
                            onExportCopy = {
                                navController.navigate(TxtPadRoute.Export(route.documentId))
                            },
                            onUpdateSettings = mainViewModel::updateSettings
                        )
                    }

                    composable<TxtPadRoute.FindReplace> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.FindReplace>()
                        val editorViewModel: EditorViewModel = viewModel(
                            key = "editor_${route.documentId}",
                            factory = EditorViewModel.Factory(route.documentId, appContainer.repository)
                        )
                        val editorState by editorViewModel.uiState.collectAsStateWithLifecycle()
                        FindReplaceScreen(
                            uiState = editorState,
                            viewModel = editorViewModel,
                            onBackToEditor = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.DocumentInfo> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.DocumentInfo>()
                        val doc = documents.firstOrNull { it.id == route.documentId }
                        DocumentInfoScreen(
                            document = doc,
                            folders = folders,
                            onBack = { navController.popBackStack() },
                            onOpenEditor = { id ->
                                val target = documents.firstOrNull { it.id == id }
                                if (target != null) openDocumentWithSecurityGate(target)
                            },
                            onExport = { d -> navController.navigate(TxtPadRoute.Export(d.id)) }
                        )
                    }

                    composable<TxtPadRoute.LockAuth> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.LockAuth>()
                        val doc = documents.firstOrNull { it.id == route.documentId }
                        LockAuthenticationScreen(
                            documentTitle = doc?.fullFileName ?: "Locked Document",
                            biometricEnabled = settings.biometricEnabled,
                            onVerifyPin = { pin -> appContainer.repository.verifyPin(pin) },
                            onBiometricSuccess = { appContainer.repository.markBiometricAuthenticated() },
                            onAuthenticated = {
                                when (route.action) {
                                    TxtPadRoute.LockAuth.ACTION_UNLOCK_PERMANENT -> {
                                        mainViewModel.unlockDocument(route.documentId)
                                        navController.popBackStack()
                                    }
                                    TxtPadRoute.LockAuth.ACTION_EXPORT_DECRYPTED -> {
                                        pendingExportDocId = route.documentId
                                        navController.popBackStack()
                                        exportTxtLauncher.launch(doc?.fullFileName ?: "Exported.txt")
                                    }
                                    else -> {
                                        navController.navigate(TxtPadRoute.Editor(route.documentId)) {
                                            popUpTo(TxtPadRoute.LockAuth(route.documentId, route.action)) {
                                                inclusive = true
                                            }
                                        }
                                    }
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.LockConfig> {
                        LockConfigurationScreen(
                            lockCredentials = lockCreds,
                            settings = settings,
                            onVerifyExistingPin = { pin -> appContainer.repository.verifyPin(pin) },
                            onSaveNewPin = { newPin -> mainViewModel.setPin(newPin) },
                            onUpdateSettings = mainViewModel::updateSettings,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.Import> {
                        ImportScreen(
                            importedDocuments = documents.filter { it.hasExternalUri },
                            onPickTxtFile = { importTxtLauncher.launch(arrayOf("text/plain", "text/*")) },
                            onOpenDoc = ::openDocumentWithSecurityGate,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.Export> { backEntry ->
                        val route = backEntry.toRoute<TxtPadRoute.Export>()
                        val preselected = documents.firstOrNull { it.id == route.documentId }
                        ExportScreen(
                            preselectedDocument = preselected,
                            allDocuments = documents,
                            onExportDocument = { doc ->
                                if (doc.isLocked) {
                                    navController.navigate(
                                        TxtPadRoute.LockAuth(doc.id, TxtPadRoute.LockAuth.ACTION_EXPORT_DECRYPTED)
                                    )
                                } else {
                                    pendingExportDocId = doc.id
                                    exportTxtLauncher.launch(doc.fullFileName)
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.BackupRestore> {
                        BackupRestoreScreen(
                            documents = documents,
                            backupPreview = uiState.backupPreview,
                            onExportZipBackup = { selectedIds ->
                                pendingBackupSelectedIds = selectedIds
                                createBackupZipLauncher.launch("TxtPad_Backup_${System.currentTimeMillis()}.zip")
                            },
                            onPickZipToRestore = {
                                openBackupZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                            },
                            onConfirmRestore = { resolution ->
                                mainViewModel.confirmRestoreBackup(resolution)
                            },
                            onDismissPreview = mainViewModel::dismissBackupPreview,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.Settings> {
                        SettingsScreen(
                            settings = settings,
                            onUpdateSettings = mainViewModel::updateSettings,
                            onOpenThemeCustomization = { navController.navigate(TxtPadRoute.ThemeCustomization) },
                            onOpenLockConfig = { navController.navigate(TxtPadRoute.LockConfig) },
                            onOpenStorageManagement = { navController.navigate(TxtPadRoute.StorageManagement) },
                            onOpenBackupRestore = { navController.navigate(TxtPadRoute.BackupRestore) },
                            onOpenAboutPrivacy = { navController.navigate(TxtPadRoute.AboutPrivacy) },
                            mcpRunning = mcpRunning,
                            mcpEndpoint = mcpEndpoint,
                            mcpToken = mcpToken,
                            mcpWriteAccess = mcpWriteAccess,
                            onToggleMcpServer = {
                                if (mcpRunning) {
                                    appContainer.mcpServer.stop()
                                    mcpRunning = false
                                    mcpEndpoint = ""
                                    mcpToken = ""
                                    mcpWriteAccess = false
                                } else {
                                    mcpEndpoint = appContainer.mcpServer.start()
                                    mcpToken = appContainer.mcpServer.getAccessToken().orEmpty()
                                    mcpRunning = true
                                }
                            },
                            onToggleMcpWriteAccess = { enabled ->
                                appContainer.mcpServer.setWriteAccessEnabled(enabled)
                                mcpWriteAccess = enabled
                            },
                            remoteMcpConnected = remoteMcpConnected,
                            remoteMcpPaired = remoteMcpPaired,
                            remoteGatewayUrl = remoteGatewayUrl,
                            onRemoteGatewayUrlChange = { remoteGatewayUrl = it },
                            onPairRemoteMcp = {
                                if (!ensureNotificationPermissionBeforeConnect()) return@SettingsScreen
                                scope.launch {
                                    val result = appContainer.remoteMcpRelay.pair(remoteGatewayUrl)
                                    result.fold(
                                        onSuccess = {
                                            remoteMcpPaired = true
                                            try {
                                                context.startForegroundService(
                                                    Intent(context, RemoteMcpForegroundService::class.java)
                                                )
                                                snackbarHostState.showSnackbar("TxtPad paired. Background connection is starting…")
                                            } catch (error: Exception) {
                                                snackbarHostState.showSnackbar(error.message ?: "Paired, but background service could not start.")
                                            }
                                        },
                                        onFailure = { snackbarHostState.showSnackbar(it.message ?: "Pairing failed.") }
                                    )
                                }
                            },
                            onToggleRemoteMcp = {
                                if (!remoteMcpConnected && !ensureNotificationPermissionBeforeConnect()) return@SettingsScreen
                                if (remoteMcpConnected) {
                                    context.startService(
                                        Intent(context, RemoteMcpForegroundService::class.java)
                                            .setAction(RemoteMcpForegroundService.ACTION_STOP)
                                    )
                                    remoteMcpConnected = false
                                } else {
                                    try {
                                        context.startForegroundService(
                                            Intent(context, RemoteMcpForegroundService::class.java)
                                        )
                                    } catch (error: Exception) {
                                        scope.launch { snackbarHostState.showSnackbar(error.message ?: "Unable to start background relay.") }
                                    }
                                }
                            },
                            onUnpairRemoteMcp = {
                                scope.launch {
                                    val result = appContainer.remoteMcpRelay.unpair(remoteGatewayUrl)
                                    result.fold(
                                        onSuccess = {
                                            context.startService(
                                                Intent(context, RemoteMcpForegroundService::class.java)
                                                    .setAction(RemoteMcpForegroundService.ACTION_STOP)
                                            )
                                            remoteMcpPaired = false
                                            remoteMcpConnected = false
                                            snackbarHostState.showSnackbar("This device was revoked and unpaired.")
                                        },
                                        onFailure = { snackbarHostState.showSnackbar(it.message ?: "Unable to revoke device.") }
                                    )
                                }
                            }                        )
                    }

                    composable<TxtPadRoute.ThemeCustomization> {
                        ThemeCustomizationScreen(
                            settings = settings,
                            onUpdateSettings = mainViewModel::updateSettings,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.StorageManagement> {
                        StorageManagementScreen(
                            settings = settings,
                            documents = documents,
                            defaultFolderDisplayName = appContainer.safStorageManager.resolveTreeDisplayName(settings.defaultTreeUri),
                            onPickDefaultFolder = { openTreeLauncher.launch(null) },
                            onClearDefaultFolder = mainViewModel::clearDefaultTreeUri,
                            onClearTemporaryDrafts = mainViewModel::clearTemporaryDrafts,
                            onOpenBackupRestore = { navController.navigate(TxtPadRoute.BackupRestore) },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<TxtPadRoute.AboutPrivacy> {
                        AboutPrivacyScreen(onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }
}

package com.examlens.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.examlens.app.ui.screens.ExamDetailScreen
import com.examlens.app.ui.screens.ExamListScreen
import com.examlens.app.ui.screens.HomeScreen
import com.examlens.app.ui.screens.ResultScreen
import com.examlens.app.ui.screens.ScanImportScreen
import com.examlens.app.ui.screens.SettingsScreen
import com.examlens.app.ui.screens.TakeExamScreen
import com.examlens.app.ui.screens.WrongBookScreen
import com.examlens.app.ui.theme.SurfaceBg
import com.examlens.app.ui.viewmodel.MainViewModel

private object Routes {
    const val HOME = "home"
    const val SCAN = "scan"
    const val EXAMS = "exams"
    const val WRONG = "wrong"
    const val EXAM_DETAIL = "exam_detail/{examId}"
    fun examDetail(examId: Long) = "exam_detail/$examId"
    const val TAKE_EXAM = "take_exam"
    const val RESULT = "result"
    const val SETTINGS = "settings"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val mainTabs = listOf(
    BottomTab(Routes.HOME, "首頁", Icons.Rounded.Home),
    BottomTab(Routes.SCAN, "匯入考卷", Icons.Rounded.CameraAlt),
    BottomTab(Routes.EXAMS, "模擬考", Icons.Rounded.Quiz),
    BottomTab(Routes.WRONG, "錯題本", Icons.Rounded.ErrorOutline)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamLensRoot(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val snackbarHostState = remember { SnackbarHostState() }
    val toastMessage by viewModel.toastMessage.collectAsState()
    val isBusyGlobal by viewModel.isBusyGlobal.collectAsState()

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val isMainTab = currentRoute in mainTabs.map { it.route }

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            // Never restore a stale detail screen on top of the Scan/Import tab
            restoreState = (route != Routes.SCAN)
        }
    }

    fun openScanReviewForAppend() {
        navController.navigate(Routes.SCAN) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    fun startExamFlow(examId: Long) {
        viewModel.startExam(examId) {
            navController.navigate(Routes.TAKE_EXAM)
        }
    }

    fun openAttemptFlow(attemptId: Long) {
        viewModel.loadAttemptDetail(attemptId) {
            navController.navigate(Routes.RESULT)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = SurfaceBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (isMainTab) {
                    TopAppBar(
                        title = { Text("手機刷題不求人", fontWeight = FontWeight.Bold) },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                        actions = {
                            IconButton(onClick = { navController.navigate(Routes.SETTINGS) }) {
                                Icon(Icons.Rounded.Settings, contentDescription = "設定")
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (isMainTab) {
                    NavigationBar(containerColor = Color.White) {
                        mainTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        viewModel = viewModel,
                        onGoScan = { navigateTab(Routes.SCAN) },
                        onGoExams = { navigateTab(Routes.EXAMS) },
                        onGoWrongBook = { navigateTab(Routes.WRONG) },
                        onGoSettings = { navController.navigate(Routes.SETTINGS) },
                        onStartExam = { startExamFlow(it) },
                        onOpenAttempt = { openAttemptFlow(it) }
                    )
                }
                composable(Routes.SCAN) {
                    ScanImportScreen(
                        viewModel = viewModel,
                        onExamSaved = { examId, wasAppended ->
                            if (wasAppended) {
                                viewModel.openExamManager(examId)
                                navController.navigate(Routes.examDetail(examId)) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = false
                                    }
                                    launchSingleTop = true
                                }
                            } else {
                                navigateTab(Routes.EXAMS)
                            }
                        }
                    )
                }
                composable(Routes.EXAMS) {
                    ExamListScreen(
                        viewModel = viewModel,
                        onStartExam = { startExamFlow(it) },
                        onManageExam = { examId ->
                            viewModel.openExamManager(examId)
                            navController.navigate(Routes.examDetail(examId))
                        },
                        onOpenAttempt = { openAttemptFlow(it) },
                        onGoScan = { navigateTab(Routes.SCAN) }
                    )
                }
                composable(
                    route = Routes.EXAM_DETAIL,
                    arguments = listOf(navArgument("examId") { type = NavType.LongType })
                ) { backStackEntry ->
                    val examId = backStackEntry.arguments?.getLong("examId") ?: -1L
                    ExamDetailScreen(
                        examId = examId,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onStartExam = { startExamFlow(it) },
                        onGoScanReview = { openScanReviewForAppend() }
                    )
                }
                composable(Routes.WRONG) {
                    WrongBookScreen(
                        viewModel = viewModel,
                        onStartCompiledExam = { startExamFlow(it) }
                    )
                }
                composable(Routes.TAKE_EXAM) {
                    TakeExamScreen(
                        viewModel = viewModel,
                        onExit = { navController.popBackStack() },
                        onFinished = {
                            navController.navigate(Routes.RESULT) {
                                popUpTo(Routes.TAKE_EXAM) { inclusive = true }
                            }
                        }
                    )
                }
                composable(Routes.RESULT) {
                    ResultScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onGoWrongBook = {
                            navController.popBackStack()
                            navigateTab(Routes.WRONG)
                        },
                        onRetakeExam = { examId ->
                            navController.popBackStack()
                            startExamFlow(examId)
                        }
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        if (isBusyGlobal) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(10.dp))
                    Text("處理中，請稍候...", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

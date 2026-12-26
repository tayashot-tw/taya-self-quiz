package com.examlens.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examlens.app.ui.navigation.ExamLensRoot
import com.examlens.app.ui.theme.ExamLensTheme
import com.examlens.app.ui.viewmodel.MainViewModel
import com.examlens.app.ui.viewmodel.MainViewModelFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ExamLensApp
        setContent {
            ExamLensTheme {
                val vm: MainViewModel = viewModel(factory = MainViewModelFactory(app))
                ExamLensRoot(viewModel = vm)
            }
        }
    }
}

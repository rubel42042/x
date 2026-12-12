package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.CheckerScreen
import com.example.ui.theme.XCheckerTheme
import com.example.viewmodel.CheckerViewModel

class MainActivity : ComponentActivity() {

    private val checkerViewModel: CheckerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XCheckerTheme {
                CheckerScreen(viewModel = checkerViewModel)
            }
        }
    }
}

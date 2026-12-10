package com.movekaki.posecam

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.movekaki.posecam.ui.ExercisePickScreen
import com.movekaki.posecam.ui.GameScreen
import com.movekaki.posecam.ui.HomeScreen
import com.movekaki.posecam.ui.MK
import com.movekaki.posecam.ui.MoveKakiTheme
import com.movekaki.posecam.ui.ProgressScreen
import com.movekaki.posecam.ui.ResultsScreen
import com.movekaki.posecam.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = AppState(this)

        setContent {
            MoveKakiTheme {
                // phone back button goes back to Home (or closes the app from Home)
                BackHandler(enabled = app.screen != Screen.Home) {
                    app.go(if (app.screen is Screen.Game) Screen.Pick else Screen.Home)
                }
                // New Android versions draw the app under the navigation bar and the camera
                // notch. safeDrawingPadding keeps every screen inside the visible area.
                Box(Modifier.fillMaxSize().background(MK.Cream).safeDrawingPadding()) {
                    when (val s = app.screen) {
                        Screen.Home -> HomeScreen(app)
                        Screen.Pick -> ExercisePickScreen(app)
                        is Screen.Game -> GameScreen(app, s.exercise, s.players)
                        Screen.Results -> ResultsScreen(app)
                        Screen.Progress -> ProgressScreen(app)
                        Screen.Settings -> SettingsScreen(app)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.refreshPet()   // pet gets hungrier while the app is closed
    }

    override fun onDestroy() {
        super.onDestroy()
        app.release()
    }
}
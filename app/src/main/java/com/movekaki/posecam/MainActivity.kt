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
import com.movekaki.posecam.ui.BalanceScreen
import com.movekaki.posecam.ui.CreateAccountScreen
import com.movekaki.posecam.ui.Eq5dScreen
import com.movekaki.posecam.ui.ExercisePickScreen
import com.movekaki.posecam.ui.GameScreen
import com.movekaki.posecam.ui.HomeScreen
import com.movekaki.posecam.ui.HostRoomScreen
import com.movekaki.posecam.ui.JoinRoomScreen
import com.movekaki.posecam.ui.LogInScreen
import com.movekaki.posecam.ui.MK
import com.movekaki.posecam.ui.MoveKakiTheme
import com.movekaki.posecam.ui.PlayerHomeScreen
import com.movekaki.posecam.ui.ProgressScreen
import com.movekaki.posecam.ui.ResultsScreen
import com.movekaki.posecam.ui.SettingsScreen
import com.movekaki.posecam.ui.WelcomeScreen

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = AppState(this)

        setContent {
            MoveKakiTheme {
                // phone back button goes back to Home (or closes the app from Home / Welcome).
                // The game room screens handle the back button themselves.
                BackHandler(enabled = app.screen != Screen.Home && app.screen != Screen.Welcome) {
                    app.go(
                        when (app.screen) {
                            Screen.LogIn, Screen.CreateAccount -> Screen.Welcome
                            is Screen.Game, Screen.Balance -> if (app.isPlayer) Screen.Home else Screen.Pick
                            else -> Screen.Home
                        }
                    )
                }
                // New Android versions draw the app under the navigation bar and the camera
                // notch. safeDrawingPadding keeps every screen inside the visible area.
                // The balance game sideways is full screen (TV mode), so it skips the padding there.
                val tvMode = app.screen == Screen.Balance &&
                        androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                Box(
                    Modifier.fillMaxSize()
                        .background(if (tvMode) androidx.compose.ui.graphics.Color.Black else MK.Cream)
                        .then(if (tvMode) Modifier else Modifier.safeDrawingPadding())
                ) {
                    when (val s = app.screen) {
                        Screen.Welcome -> WelcomeScreen(app)
                        Screen.LogIn -> LogInScreen(app)
                        Screen.CreateAccount -> CreateAccountScreen(app)
                        Screen.Home -> if (app.isPlayer) PlayerHomeScreen(app) else HomeScreen(app)
                        Screen.Pick -> ExercisePickScreen(app)
                        // key: a new race starts fresh even if it is the same exercise again
                        is Screen.Game -> androidx.compose.runtime.key(s) { GameScreen(app, s.exercise, s.players, s.room) }
                        is Screen.HostRoom -> HostRoomScreen(app, s.exercise)
                        Screen.JoinRoom -> JoinRoomScreen(app)
                        Screen.Results -> ResultsScreen(app)
                        Screen.Progress -> ProgressScreen(app)
                        Screen.Settings -> SettingsScreen(app)
                        Screen.Eq5d -> Eq5dScreen(app)
                        Screen.Balance -> BalanceScreen(app)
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
package com.movekaki.posecam.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movekaki.posecam.AppState
import com.movekaki.posecam.i18n.T
import com.movekaki.posecam.Screen
import com.movekaki.posecam.data.SessionResult
import com.movekaki.posecam.i18n.Language
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun ProgressScreen(app: AppState) {
    val sessions = app.sessions.sortedByDescending { it.timestamp }
    val lang = Language.current
    // dates in the chosen language, e.g. "Thu 10 Dec" / "Kha 10 Dis" / "周四 12月10日"
    val fmt = remember(lang) { SimpleDateFormat("EEE d MMM, h:mm a", lang.locale) }

    Column(Modifier.fillMaxSize().background(MK.Cream)) {
        TopBar(T.progressTitle, onBack = { app.go(Screen.Home) })
        TwoPane(Modifier.fillMaxSize().padding(16.dp), first = { half ->
            Column(half, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MKCard(Modifier.fillMaxWidth()) {
                    Column {
                        Text(T.streakDays(app.streak), style = MaterialTheme.typography.titleLarge)
                        Text(T.sessions(sessions.size), style = MaterialTheme.typography.titleMedium)
                        Text(T.goodRepsN(sessions.sumOf { it.goodReps }), style = MaterialTheme.typography.titleMedium)
                        val avg = if (sessions.isEmpty()) 0 else (sessions.map { it.accuracy }.average() * 100).toInt()
                        Text(T.averageForm(avg), style = MaterialTheme.typography.titleMedium)
                    }
                }
                MKCard(Modifier.fillMaxWidth().weight(1f)) {
                    Column {
                        Text(T.chartTitle, style = MaterialTheme.typography.titleMedium)
                        RepsChart(sessions.take(10).reversed(), Modifier.fillMaxSize().padding(top = 8.dp))
                    }
                }
            }
        }, second = { half ->
            LazyColumn(half, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (sessions.isEmpty()) item {
                    Text(T.noSessions, style = MaterialTheme.typography.titleMedium)
                }
                items(sessions) { s -> SessionRow(s, fmt.format(Date(s.timestamp))) }
            }
        })
    }
}

@Composable
private fun SessionRow(s: SessionResult, date: String) {
    MKCard(Modifier.fillMaxWidth()) {
        Column {
            Text("${s.exercise.emoji} ${T.title(s.exercise)}   ${"⭐".repeat(s.stars)}", style = MaterialTheme.typography.titleMedium)
            Text(date, style = MaterialTheme.typography.bodyLarge, color = Color.DarkGray)
            Text(
                T.sessionLine(s.goodReps, s.totalReps, (s.accuracy * 100).toInt()),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Simple bar chart drawn with Canvas. Green part = good reps, red = reps to fix. */
@Composable
private fun RepsChart(list: List<SessionResult>, modifier: Modifier) {
    val paint = remember { Paint().apply { textAlign = Paint.Align.CENTER; isAntiAlias = true } }
    Canvas(modifier) {
        if (list.isEmpty()) return@Canvas
        val maxReps = list.maxOf { it.totalReps }.coerceAtLeast(1)
        val slot = size.width / list.size
        val barW = slot * 0.6f
        val chartH = size.height - 56f
        paint.textSize = 44f
        paint.color = Color.DarkGray.toArgb()
        list.forEachIndexed { i, s ->
            val x = i * slot + (slot - barW) / 2f
            val goodH = chartH * s.goodReps / maxReps
            val badH = chartH * s.badReps / maxReps
            drawRect(MK.Good, Offset(x, chartH - goodH), Size(barW, goodH))
            drawRect(MK.Bad.copy(alpha = 0.7f), Offset(x, chartH - goodH - badH), Size(barW, badH))
            drawContext.canvas.nativeCanvas.drawText(s.exercise.emoji, x + barW / 2, size.height - 6f, paint)
        }
    }
}
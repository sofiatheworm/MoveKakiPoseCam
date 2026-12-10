package com.movekaki.posecam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movekaki.posecam.i18n.T

// Colours: calm and muted, but still dark enough to read easily.
// Every button colour keeps white text readable (large-text contrast).
object MK {
    val Teal = Color(0xFF3F7A7C)      // sage teal: main buttons
    val TealDark = Color(0xFF2D5759)  // titles and headings
    val Water = Color(0xFF9CC6CF)
    val WaterDeep = Color(0xFF6A9FAD)
    val Orange = Color(0xFFBF6F42)    // soft terracotta: main action
    val Cream = Color(0xFFF6F2EA)     // page background
    val Good = Color(0xFF4F7F56)
    val Bad = Color(0xFFA94B48)
    val Ink = Color(0xFF2E2E2E)
    val Soft = Color(0xFFFFFFFF)
    val Card = Color(0xFFFFFDF9)      // warm white for cards
    val Line = Color(0xFFDCD5C9)      // thin borders
    val Mist = Color(0xFFE6EFEF)      // light teal tint (speech bubble)
}

/**
 * Large type for elderly users. Smallest text in the app is 22sp (bodyMedium).
 * Use these styles instead of fixed fontSize values so everything stays in step.
 */
private val BigType = Typography(
    displayLarge = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 72.sp),
    headlineLarge = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, lineHeight = 52.sp),
    headlineMedium = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp),
    headlineSmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp),
    titleLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp),
    titleMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 34.sp),
    bodyLarge = TextStyle(fontSize = 24.sp, lineHeight = 32.sp),
    bodyMedium = TextStyle(fontSize = 22.sp, lineHeight = 30.sp),
    labelLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun MoveKakiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = MK.Teal,
            onPrimary = Color.White,
            primaryContainer = MK.Mist,
            onPrimaryContainer = MK.TealDark,
            secondary = MK.Orange,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF3E3D7),
            onSecondaryContainer = Color(0xFF5A3420),
            tertiary = MK.Good,
            background = MK.Cream,
            surface = MK.Card,
            surfaceVariant = Color(0xFFEDE8DF),
            onSurfaceVariant = Color(0xFF55524C),
            surfaceTint = Color.Transparent,
            outline = MK.Line,
            error = MK.Bad,
            onBackground = MK.Ink,
            onSurface = MK.Ink,
        ),
        typography = BigType,
        content = content,
    )
}

/** Big chunky button, easy to tap for elderly users (at least 88dp tall). */
@Composable
fun BigButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MK.Teal,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 88.dp),
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun BigOutlineButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 80.dp),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(3.dp, MK.Teal.copy(alpha = 0.7f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MK.Card),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MK.TealDark, textAlign = TextAlign.Center)
    }
}

@Composable
fun MKCard(modifier: Modifier = Modifier, color: Color = MK.Card, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = color),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Box(Modifier.padding(20.dp)) { content() }
    }
}

/** Labelled bar, e.g. "Full 🍚  ████░░" */
@Composable
fun StatBar(label: String, value: Float, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            Text("${value.toInt()}%", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(24.dp),
            strokeCap = StrokeCap.Round,
            color = color,
            trackColor = color.copy(alpha = 0.15f),
        )
    }
}

/** Screen title bar with a big Back button. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (onBack != null) BigOutlineButton(T.back, onClick = onBack)
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
    }
}
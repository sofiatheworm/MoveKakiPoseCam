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

// Colours: high contrast, warm and friendly
object MK {
    val Teal = Color(0xFF0E7C86)
    val TealDark = Color(0xFF075A61)
    val Water = Color(0xFF4FC3D9)
    val WaterDeep = Color(0xFF2196B6)
    val Orange = Color(0xFFFF8F00)
    val Cream = Color(0xFFFFF8EC)
    val Good = Color(0xFF2E7D32)
    val Bad = Color(0xFFC62828)
    val Ink = Color(0xFF1B1B1B)
    val Soft = Color(0xFFFFFFFF)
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
            secondary = MK.Orange,
            background = MK.Cream,
            surface = Color.White,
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
        border = BorderStroke(4.dp, MK.Teal),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MK.TealDark, textAlign = TextAlign.Center)
    }
}

@Composable
fun MKCard(modifier: Modifier = Modifier, color: Color = Color.White, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = color),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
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
            trackColor = color.copy(alpha = 0.2f),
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
        if (onBack != null) BigOutlineButton("← Back", onClick = onBack)
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MK.TealDark)
    }
}
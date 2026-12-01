package com.reconvene.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reconvene.ui.theme.ReconveneTheme

// Initials keep one size at every font scale, so the circle never clips them. The name next to
// the circle is what TalkBack reads.
@Composable
fun Initials(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val fontSize = with(LocalDensity.current) { (size * 0.375f).toSp() }
    Surface(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
        shape = CircleShape,
        color = ReconveneTheme.colors.surfaceDim,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(initialsOf(name), style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize))
        }
    }
}

fun initialsOf(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

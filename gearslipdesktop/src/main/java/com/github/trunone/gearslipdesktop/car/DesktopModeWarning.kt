package com.github.trunone.gearslipdesktop.car

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.theme.GsColors
import com.github.trunone.gearslipdesktop.car.theme.GsIconBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Why desktop mode isn't on the car screen, kept up until the driver dismisses it or the next
 * screen starts. A short toast was too easy to miss while pulling out of a parking spot.
 */
internal object DesktopModeWarning {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun show(text: String) {
        _message.value = text
    }

    fun clear() {
        _message.value = null
    }
}

/** A persistent warning card on the car display: desktop mode was chosen but couldn't start. */
@Composable
internal fun DesktopModeWarningOverlay(modifier: Modifier = Modifier) {
    val message by DesktopModeWarning.message.collectAsState()
    val text = message ?: return
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive },
        shape = RoundedCornerShape(24.dp),
        color = scheme.errorContainer,
        contentColor = scheme.onErrorContainer,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Text(
                text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            GsIconBox(
                onClick = { DesktopModeWarning.clear() },
                modifier = Modifier.size(48.dp),
                colors = GsColors(Color.Transparent, scheme.onErrorContainer),
                shape = CircleShape,
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
            }
        }
    }
}

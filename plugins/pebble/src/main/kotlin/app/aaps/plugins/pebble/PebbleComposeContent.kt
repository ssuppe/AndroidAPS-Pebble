package app.aaps.plugins.pebble

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.ui.compose.ComposablePluginContent
import app.aaps.core.ui.compose.ToolbarConfig
import java.util.UUID

internal class PebbleComposeContent(
    private val uuidProvider: TargetUuidProvider,
    private val rh: ResourceHelper,
    private val aapsLogger: AAPSLogger
) : ComposablePluginContent {

    @Composable
    override fun Render(
        setToolbarConfig: (ToolbarConfig) -> Unit,
        onNavigateBack: () -> Unit,
        onSettings: (() -> Unit)?
    ) {
        val context = LocalContext.current
        val title = stringResource(R.string.pebble)
        var watchfaceUuid by remember { mutableStateOf(uuidProvider.getTargetUuid().toString()) }
        var controllerUuid by remember { mutableStateOf(uuidProvider.getControllerUuid().toString()) }

        LaunchedEffect(title) {
            setToolbarConfig(
                ToolbarConfig(
                    title = title,
                    navigationIcon = {},
                    actions = {}
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = watchfaceUuid,
                onValueChange = { watchfaceUuid = it },
                label = { Text(stringResource(R.string.pebble_target_uuid_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = controllerUuid,
                onValueChange = { controllerUuid = it },
                label = { Text(stringResource(R.string.pebble_controller_uuid_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    val trimmedWatchface = watchfaceUuid.trim()
                    val trimmedController = controllerUuid.trim()
                    aapsLogger.debug(
                        LTag.PEBBLE,
                        "PebbleComposeContent: Save clicked. Watchface: {}, Controller: {}",
                        trimmedWatchface,
                        trimmedController
                    )
                    try {
                        UUID.fromString(trimmedWatchface)
                        UUID.fromString(trimmedController)
                        uuidProvider.saveTargetUuid(trimmedWatchface)
                        uuidProvider.saveControllerUuid(trimmedController)
                        Toast.makeText(context, rh.gs(R.string.pebble_saved), Toast.LENGTH_SHORT).show()
                    } catch (e: IllegalArgumentException) {
                        aapsLogger.warn(LTag.PEBBLE, "PebbleComposeContent: Invalid UUID format entered")
                        Toast.makeText(context, rh.gs(R.string.pebble_invalid_uuid), Toast.LENGTH_SHORT).show()
                    }
                }
            ) {
                Text(stringResource(R.string.pebble_save))
            }
        }
    }
}

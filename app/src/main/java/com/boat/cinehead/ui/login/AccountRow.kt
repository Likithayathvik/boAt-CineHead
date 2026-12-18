package com.boat.cinehead.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.boat.cinehead.AiProjectorRemoteApp
import com.boat.cinehead.ui.theme.ProjectorRed

/** "Logged in as ba•••••@gmail.com" with a Log out button (asks first), for the Settings dialogs. */
@Composable
fun AccountRow(onLogOut: () -> Unit) {
    val context = LocalContext.current
    val login = remember { (context.applicationContext as AiProjectorRemoteApp).accountStore.maskedLogin }
    var confirm by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Logged in as", style = MaterialTheme.typography.labelSmall)
            Text(login ?: "boAt account", style = MaterialTheme.typography.bodyLarge)
        }
        OutlinedButton(onClick = { confirm = true }) { Text("Log out", color = ProjectorRed) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Log out?") },
            text = { Text("You'll need to log in with your phone number or email and an OTP to use the remote again.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; onLogOut() }) { Text("Log out", color = ProjectorRed) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

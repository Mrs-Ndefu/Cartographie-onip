package com.onip.cartoonip.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onip.cartoonip.ui.common.PasswordField
import com.onip.cartoonip.BuildConfig
import com.onip.cartoonip.R
import com.onip.cartoonip.data.SessionManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(onLoginSuccess: () -> Unit, viewModel: LoginViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()

    // Arrangement.Top (pas Center) : avec verticalScroll, un contenu plus haut que l'écran (clavier
    // ouvert notamment, via imePadding) pousserait sinon le logo au-dessus du bord visible sans
    // aucun moyen d'y remonter — il resterait invisible en permanence.
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Top,
    ) {
        Image(
            painter = painterResource(R.drawable.onip_logo),
            contentDescription = "Logo ONIP",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(0.8f).padding(top = 24.dp, bottom = 20.dp).align(Alignment.CenterHorizontally),
        )
        Text(
            text = "ADRESSAGE",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Enregistrement des foyers sur le terrain",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp, top = 4.dp),
            textAlign = TextAlign.Center,
        )

        OutlinedTextField(
            value = uiState.username,
            onValueChange = viewModel::onUsernameChange,
            // E-mail, ou matricule ONIP (ONIP-00012) pour qui n'a pas d'e-mail.
            label = { Text("E-mail ou matricule") },
            placeholder = { Text("agent@onip.cd ou ONIP-00012") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        )
        PasswordField(
            value = uiState.password,
            onValueChange = viewModel::onPasswordChange,
            label = "Mot de passe",
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
        )

        uiState.notice?.let { notice ->
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        uiState.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        Button(
            onClick = { viewModel.login(onLoginSuccess) },
            enabled = !uiState.isLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (uiState.isLoading) {
                CircularProgressIndicator(modifier = Modifier.padding(4.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text("Se connecter")
            }
        }

        // Adresse du serveur : fixée sur l'adresse ONIP dans la version publiée (aucun réglage
        // visible). Modifiable seulement dans la version de développement.
        if (!SessionManager.SERVER_EDITABLE) return@Column
        val isDefaultServer = uiState.baseUrl.trim().trimEnd('/') == SessionManager.DEFAULT_BASE_URL
        var showServer by rememberSaveable { mutableStateOf(false) }
        if (showServer || !isDefaultServer) {
            OutlinedTextField(
                value = uiState.baseUrl,
                onValueChange = viewModel::onBaseUrlChange,
                label = { Text("Adresse du serveur") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
            )
            if (!isDefaultServer) {
                TextButton(
                    onClick = { viewModel.onBaseUrlChange(SessionManager.DEFAULT_BASE_URL) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Rétablir l'adresse ONIP") }
            }
        } else {
            TextButton(
                onClick = { showServer = true },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) { Text("Paramètres du serveur") }
        }
    }

    // Version de l'application, en bas à droite : permet de vérifier d'un coup d'œil qu'une
    // tablette a bien la dernière version.
    Text(
        text = "Version ${BuildConfig.VERSION_NAME}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
    )
    }
}

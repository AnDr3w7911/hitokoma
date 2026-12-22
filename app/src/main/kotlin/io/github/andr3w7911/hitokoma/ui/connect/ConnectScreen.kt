package io.github.andr3w7911.hitokoma.ui.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.ui.errorText
import io.github.andr3w7911.hitokoma.ui.rememberLocalNetworkRequest
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ConnectScreen(model: ConnectViewModel = koinViewModel()) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.connect_title), style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(
                value = model.address,
                onValueChange = model::onAddressChange,
                label = { Text(stringResource(R.string.connect_address)) },
                placeholder = { Text(stringResource(R.string.connect_address_example)) },
                singleLine = true,
                enabled = !model.connecting,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model.apiKey,
                onValueChange = model::onKeyChange,
                label = { Text(stringResource(R.string.connect_key)) },
                supportingText = { Text(stringResource(R.string.connect_key_help)) },
                singleLine = true,
                enabled = !model.connecting,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { model.connect() }),
                modifier = Modifier.fillMaxWidth(),
            )
            model.error?.let { Text(connectErrorText(it), color = MaterialTheme.colorScheme.error) }
            val blocked = (model.error as? ConnectError.Komga)?.error is KomgaException.LocalNetworkBlocked
            val ask = rememberLocalNetworkRequest(onAllowed = model::connect)
            Button(if (blocked) ask else model::connect, enabled = !model.connecting) {
                if (model.connecting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(if (blocked) R.string.allow_access else R.string.connect_button))
                }
            }
        }
    }
}

@Composable
private fun connectErrorText(error: ConnectError): String = when (error) {
    ConnectError.NoAddress -> stringResource(R.string.error_no_address)
    ConnectError.BadAddress -> stringResource(R.string.error_address)
    ConnectError.NotHttps -> stringResource(R.string.error_not_https)
    ConnectError.BadKey -> stringResource(R.string.error_key)
    ConnectError.NotSaved -> stringResource(R.string.error_not_saved)
    is ConnectError.Komga -> errorText(error.error)
}

package io.github.andr3w7911.hitokoma.ui.connect

import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.ui.errorText
import io.github.andr3w7911.hitokoma.ui.rememberLocalNetworkRequest
import org.koin.compose.viewmodel.koinViewModel

/** Compose only takes the field for an email address, but it's also the name that password managers save a password with. */
internal val LoginEmail = ContentType.Username + ContentType.EmailAddress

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
            if (model.usesOwnKey) {
                SecretField(
                    value = model.apiKey,
                    onValueChange = model::onKeyChange,
                    label = stringResource(R.string.connect_key),
                    help = stringResource(R.string.connect_key_help),
                    show = stringResource(R.string.connect_key_show),
                    hide = stringResource(R.string.connect_key_hide),
                    enabled = !model.connecting,
                    onGo = model::connect,
                )
            } else {
                OutlinedTextField(
                    value = model.email,
                    onValueChange = model::onEmailChange,
                    label = { Text(stringResource(R.string.connect_email)) },
                    singleLine = true,
                    enabled = !model.connecting,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = LoginEmail },
                )
                SecretField(
                    value = model.password,
                    onValueChange = model::onPasswordChange,
                    label = stringResource(R.string.connect_password),
                    help = stringResource(R.string.connect_password_help),
                    show = stringResource(R.string.connect_password_show),
                    hide = stringResource(R.string.connect_password_hide),
                    enabled = !model.connecting,
                    onGo = model::connect,
                )
            }
            model.error?.let {
                key(model.tries) { ErrorMessage(connectErrorText(it)) }
            }
            val blocked = (model.error as? ConnectError.Komga)?.error is KomgaException.LocalNetworkBlocked
            val ask = rememberLocalNetworkRequest(onAnswer = model::connect)
            Button(if (blocked) ask else model::connect, enabled = !model.connecting) {
                if (model.connecting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(if (blocked) R.string.allow_access else R.string.connect_button))
                }
            }
            TextButton(model::switchMethod, enabled = !model.connecting) {
                Text(stringResource(if (model.usesOwnKey) R.string.connect_use_password else R.string.connect_use_key))
            }
            Text(
                stringResource(R.string.connect_download),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Scrolls to itself, because it can be under the keyboard, and TalkBack reads it out. Both only happen when it's new. */
@Composable
private fun ErrorMessage(text: String) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(place) { place.bringIntoView() }
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.bringIntoViewRequester(place).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Starts hidden, and is again when the user comes back. [show] and [hide] are what screen readers call the button. */
@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    help: String,
    show: String,
    hide: String,
    enabled: Boolean,
    onGo: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    // Not when the user leaves, so that the window stays secure until they're back.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { shown = false }
    if (shown) SecureWindow()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = { Text(help) },
        trailingIcon = {
            // It also works while signing in, so it shouldn't get the field's disabled color.
            IconButton(
                onClick = { shown = !shown },
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) {
                Icon(painterResource(if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye), if (shown) hide else show)
            }
        },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password, // Compose also tells password managers about it.
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Keeps the screen out of Recents, which would still show the text after leaving the app, and Android's content capture. */
@Composable
private fun SecureWindow() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        window.addFlags(FLAG_SECURE)
        onDispose { window.clearFlags(FLAG_SECURE) }
    }
}

@Composable
private fun connectErrorText(error: ConnectError): String = when (error) {
    ConnectError.NoAddress -> stringResource(R.string.error_no_address)
    ConnectError.BadAddress -> stringResource(R.string.error_address)
    ConnectError.NotHttps -> stringResource(R.string.error_not_https)
    ConnectError.NoLogin -> stringResource(R.string.error_no_login)
    ConnectError.BadKey -> stringResource(R.string.error_key)
    ConnectError.KeysNotAllowed -> stringResource(R.string.error_keys_not_allowed)
    ConnectError.KomgaTooOld -> stringResource(R.string.error_komga_too_old)
    ConnectError.NotSaved -> stringResource(R.string.error_not_saved)
    ConnectError.WrongPath -> stringResource(R.string.error_wrong_path)
    is ConnectError.Komga -> errorText(error.error)
}

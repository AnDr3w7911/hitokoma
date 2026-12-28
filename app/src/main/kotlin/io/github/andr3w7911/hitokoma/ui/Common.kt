package io.github.andr3w7911.hitokoma.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.LOCAL_NETWORK_PERMISSION
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

@Composable
fun errorText(error: KomgaException): String = when (error) {
    is KomgaException.Unreachable -> stringResource(
        when {
            error.isAboutCertificate() -> R.string.error_certificate
            error.cause is SSLException -> R.string.error_not_secure
            else -> R.string.error_unreachable
        },
    )
    is KomgaException.LocalNetworkBlocked -> stringResource(R.string.error_local_network)
    is KomgaException.KeyRejected -> stringResource(R.string.error_key_rejected)
    is KomgaException.LoginRejected -> stringResource(R.string.error_login_rejected)
    is KomgaException.NotAllowed -> stringResource(R.string.error_not_allowed)
    is KomgaException.NotFound -> stringResource(R.string.error_not_found)
    is KomgaException.UnexpectedAnswer -> stringResource(R.string.error_not_komga)
    is KomgaException.ServerError -> stringResource(R.string.error_server, error.status)
}

private fun Throwable.isAboutCertificate() =
    generateSequence(this) { it.cause }.take(10).any { it is CertificateException || it is SSLPeerUnverifiedException }

/**
 * Asks for the local network permission, then calls [onAnswer]. Trying again makes sense whatever the answer: by now a VPN
 * or another network may reach the server without the permission.
 */
@Composable
fun rememberLocalNetworkRequest(onAnswer: () -> Unit): () -> Unit {
    val latest by rememberUpdatedState(onAnswer)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { latest() }
    return { launcher.launch(LOCAL_NETWORK_PERMISSION) }
}

/**
 * Turns the screen to one of the directions in [ActivityInfo], or lets the phone decide. Android keeps that until it's
 * set again, even if it stops the app meanwhile, so every screen has to set it.
 */
@Composable
fun ScreenDirection(direction: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
    val activity = LocalActivity.current
    LaunchedEffect(activity, direction) { activity?.requestedOrientation = direction }
}

/** With [onTitle], the title can be tapped for what [titleAction] says. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TitleBar(
    title: String,
    onBack: (() -> Unit)? = null,
    onTitle: (() -> Unit)? = null,
    titleAction: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            if (onTitle == null) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Row(
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            onClickLabel = titleAction,
                            role = Role.Button,
                            onClick = dropUnlessResumed(block = onTitle),
                        )
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(painterResource(R.drawable.ic_drop_down), contentDescription = null)
                }
            }
        },
        navigationIcon = { if (onBack != null) BackButton(onBack) },
        actions = actions,
    )
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = dropUnlessResumed(block = onBack)) {
        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
    }
}

/** Something the user can choose in a menu. If it's one of several settings, [isChosen] tells which one is on. */
class Action(val label: String, val onClick: () -> Unit, val isChosen: Boolean? = null)

/** The [actions] stay as they were when the menu opened, so none changes just before the user taps it. */
@Composable
fun ActionMenu(open: Boolean, actions: List<Action>, onDismiss: () -> Unit) {
    DropdownMenu(open, onDismiss, if (actions.any { it.isChosen != null }) Modifier.selectableGroup() else Modifier) {
        // This is only here while the menu can be seen, so the next time it starts with the newest actions.
        val shown = remember { actions }
        for (action in shown) {
            val isChosen = action.isChosen
            DropdownMenuItem(
                text = { Text(action.label) },
                onClick = { onDismiss(); action.onClick() },
                modifier = if (isChosen == null) {
                    Modifier
                } else {
                    Modifier.semantics { role = Role.RadioButton; selected = isChosen }
                },
                trailingIcon = if (isChosen == true) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                } else {
                    null
                },
            )
        }
    }
}

/** The button for a menu in the [TitleBar]. */
@Composable
fun MoreButton(actions: List<Action>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options))
        }
        ActionMenu(open, actions, onDismiss = { open = false })
    }
}

/** What the user can change about a book, given how far Komga has [saved] that it was read. */
@Composable
fun markActions(saved: KomgaBook.ReadProgress?, onMarkRead: () -> Unit, onMarkUnread: () -> Unit) = buildList {
    if (saved?.completed != true) add(Action(stringResource(R.string.mark_read), onMarkRead))
    // Komga does the same for both, but a book that was only started isn't read.
    val unread = if (saved?.completed == true) R.string.mark_unread else R.string.reset_progress
    if (saved != null) add(Action(stringResource(unread), onMarkUnread))
}

@Composable
fun CenteredProgress(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/**
 * How much of a book was read, to draw over a cover. It fills in the direction the book is read, whatever the phone's
 * language. It's white with a dark edge in both themes, because the theme's own colors get lost on some pictures.
 */
@Composable
fun ReadBar(progress: Float, rightToLeft: Boolean, modifier: Modifier = Modifier) {
    val direction = if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        LinearProgressIndicator(
            { progress },
            modifier.background(Color.Black.copy(alpha = 0.75f)).padding(2.dp).fillMaxWidth(),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.3f),
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

/** What went wrong, with a button to try again or to allow what was missing. */
@Composable
fun CenteredError(error: KomgaException, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    if (error is KomgaException.LocalNetworkBlocked) {
        val ask = rememberLocalNetworkRequest(onAnswer = onRetry)
        CenteredMessage(errorText(error), modifier, stringResource(R.string.allow_access), onRetry = ask)
    } else {
        CenteredMessage(errorText(error), modifier, onRetry = onRetry)
    }
}

/** Says that something the user asked for didn't work. */
@Composable
fun FailureDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.ok)) } },
        title = { Text(title) },
        text = { Text(text) },
    )
}

/** A message in the middle of the screen, with a button to try again if [onRetry] is set. */
@Composable
fun CenteredMessage(
    text: String,
    modifier: Modifier = Modifier,
    retryLabel: String = stringResource(R.string.retry),
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (onRetry != null) Button(onRetry) { Text(retryLabel) }
    }
}

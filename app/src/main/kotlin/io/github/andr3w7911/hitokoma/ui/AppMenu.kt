package io.github.andr3w7911.hitokoma.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.SignOut
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

class SignOutViewModel(private val signOut: SignOut) : ViewModel() {
    var failed by mutableStateOf(false)
        private set

    fun signOut() {
        viewModelScope.launch { failed = !signOut.invoke() }
    }

    fun onFailureSeen() {
        failed = false
    }
}

/** The menu for the licenses and signing out. It also says so if signing out didn't work. */
@Composable
fun AppMenu(onLicenses: () -> Unit, model: SignOutViewModel = koinViewModel()) {
    MoreButton(
        listOf(
            Action(stringResource(R.string.licenses), dropUnlessResumed(block = onLicenses)),
            Action(stringResource(R.string.sign_out), model::signOut),
        ),
    )
    if (model.failed) {
        FailureDialog(
            title = stringResource(R.string.sign_out_failed),
            text = stringResource(R.string.sign_out_failed_help),
            onDismiss = model::onFailureSeen,
        )
    }
}

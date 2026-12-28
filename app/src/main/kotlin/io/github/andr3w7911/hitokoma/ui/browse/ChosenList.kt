package io.github.andr3w7911.hitokoma.ui.browse

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.ListChoice
import io.github.andr3w7911.hitokoma.data.komga.ListFilter
import io.github.andr3w7911.hitokoma.data.komga.ListOrder
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.ActionMenu
import io.github.andr3w7911.hitokoma.ui.CenteredProgress

/**
 * Shows the [content] below two chips: one with its order, and one with what's in it. Tapping them is how the user gets to
 * choose from these [orders], which come with their names, and from what to leave out. The content starts at the top then.
 */
@Composable
fun ChosenList(
    choice: ListChoice?,
    orders: Map<ListOrder, Int>,
    onChoose: (ListChoice) -> Unit,
    insets: PaddingValues,
    content: @Composable (ListChoice, insets: PaddingValues) -> Unit,
) {
    if (choice == null) {
        CenteredProgress(Modifier.padding(insets))
        return
    }
    val direction = LocalLayoutDirection.current
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    /** One of the options in a menu. */
    @Composable
    fun option(@StringRes name: Int, changed: ListChoice) =
        Action(stringResource(name), onClick = { if (changed != choice) onChoose(changed) }, isChosen = changed == choice)

    Column {
        FlowRow(
            Modifier.padding(start = start + 16.dp, top = insets.calculateTopPadding(), end = end + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val order = stringResource(orders.getValue(choice.order))
            MenuChip(
                order,
                spoken = stringResource(R.string.list_sorted_by, order),
                actions = orders.map { (order, name) -> option(name, choice.copy(order = order)) },
            )
            val filter = stringResource(choice.filter.title)
            MenuChip(
                filter,
                spoken = stringResource(R.string.list_shows, filter),
                actions = ListFilter.entries.map { option(it.title, choice.copy(filter = it)) },
                isOn = choice.filter != ListFilter.Everything,
            )
        }
        // As text, because the hash of an enum changes when Android restarts the app. The place in the list would be lost.
        key("$choice") {
            content(choice, PaddingValues(start = start, end = end, bottom = insets.calculateBottomPadding()))
        }
    }
}

/** Shows a setting and opens a menu to change it. It stands out if it [isOn]. */
@Composable
private fun MenuChip(label: String, spoken: String, actions: List<Action>, isOn: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        AssistChip(
            onClick = dropUnlessResumed { open = true }, // Not for the second tap of a double tap on a library.
            label = { Text(label) },
            modifier = Modifier.semantics { contentDescription = spoken; role = Role.DropdownList },
            leadingIcon = if (isOn) ({ ChipIcon(R.drawable.ic_check) }) else null,
            trailingIcon = { ChipIcon(R.drawable.ic_drop_down) },
            colors = if (isOn) {
                AssistChipDefaults.assistChipColors(
                    containerColor = colors.secondaryContainer,
                    labelColor = colors.onSecondaryContainer,
                    leadingIconContentColor = colors.onSecondaryContainer,
                    trailingIconContentColor = colors.onSecondaryContainer,
                )
            } else {
                AssistChipDefaults.assistChipColors()
            },
            border = if (isOn) null else AssistChipDefaults.assistChipBorder(enabled = true),
        )
        ActionMenu(open, actions, onDismiss = { open = false })
    }
}

@Composable
private fun ChipIcon(icon: Int) =
    Icon(painterResource(icon), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))

@get:StringRes
private val ListFilter.title
    get() = when (this) {
        ListFilter.Everything -> R.string.filter_everything
        ListFilter.Unfinished -> R.string.filter_unfinished
        ListFilter.Reading -> R.string.filter_reading
    }

/** Says why there's nothing in the list of a [library]. */
@Composable
fun emptyText(library: PickedLibrary, filter: ListFilter): String {
    val isAll = library.id == null
    return stringResource(
        when (filter) {
            ListFilter.Everything -> if (isAll) R.string.all_libraries_empty else R.string.library_empty
            ListFilter.Unfinished -> if (isAll) R.string.all_libraries_finished else R.string.library_finished
            ListFilter.Reading -> if (isAll) R.string.all_libraries_not_reading else R.string.library_not_reading
        },
    )
}

/** Null if nothing is left out. */
fun showEverything(choice: ListChoice, onChoose: (ListChoice) -> Unit): (() -> Unit)? =
    if (choice.filter == ListFilter.Everything) null else ({ onChoose(choice.copy(filter = ListFilter.Everything)) })

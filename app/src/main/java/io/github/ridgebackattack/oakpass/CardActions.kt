package io.github.ridgebackattack.oakpass

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Optionen für eine Kachel der Übersicht (lange drücken). Bei einem Stapel gelten Favorit, Archiv und Löschen
 * für alle Karten darin.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardActionsSheet(card: Card, onDismiss: () -> Unit, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val members = CardStore.stackMembers(card).ifEmpty { listOf(card) }
    val stacked = members.size > 1
    val favorite = members.any { it.favorite }
    val tickets = members.all { Categories.isTicket(it.category) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            ListItem(
                headlineContent = {
                    Text(card.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = if (stacked) {
                    { Text(if (tickets) plural(R.plurals.pl_tickets, members.size) else str(R.string.stack_count, members.size)) }
                } else null,
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            )
            HorizontalDivider()
            Action(Icons.AutoMirrored.Filled.OpenInNew, str(R.string.open)) { onDismiss(); onOpen() }
            Action(Icons.Default.Edit, str(R.string.edit)) { onDismiss(); onEdit() }
            Action(if (favorite) Icons.Default.Star else Icons.Default.StarBorder, str(if (favorite) R.string.fav_remove else R.string.fav_add)) {
                onDismiss()
                CardStore.saveAll(members.map { it.copy(favorite = !favorite) })
            }
            Action(if (card.archived) Icons.Default.Unarchive else Icons.Default.Archive, str(if (card.archived) R.string.unarchive else R.string.do_archive)) {
                onDismiss()
                CardStore.saveAll(members.map { it.copy(archived = !card.archived, redeemedAt = if (card.archived) null else it.redeemedAt) })
            }
            if (stacked) Action(Icons.Default.LayersClear, str(R.string.stack_dissolve)) {
                onDismiss()
                CardStore.saveAll(members.map { it.copy(stack = "") })
            }
            Action(Icons.Default.Delete, if (stacked) str(R.string.stack_delete) else str(R.string.delete), danger = true) {
                onDismiss()
                onDelete()
            }
        }
    }
}

@Composable
private fun Action(icon: ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    ListItem(
        headlineContent = { Text(text, color = color) },
        leadingContent = { Icon(icon, contentDescription = null, tint = color) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Rückfrage vor dem Löschen einer Karte bzw. eines ganzen Stapels. */
@Composable
fun DeleteCardDialog(card: Card, onDone: () -> Unit) {
    val members = CardStore.stackMembers(card).ifEmpty { listOf(card) }
    if (members.size > 1) {
        ConfirmDialog(
            str(R.string.stack_delete), plural(R.plurals.pl_stack_delete_text, members.size), str(R.string.delete),
            onConfirm = { CardStore.deleteMany(members.map { it.id }) }, onDismiss = onDone,
        )
    } else {
        ConfirmDialog(
            str(R.string.delete_title), str(R.string.delete_text, card.displayName), str(R.string.delete),
            onConfirm = { CardStore.delete(card.id) }, onDismiss = onDone,
        )
    }
}

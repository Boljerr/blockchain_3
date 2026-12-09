package lt.vu.transitticket.ui.components

import android.content.ClipData
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import lt.vu.transitticket.chain.DisplayStatus
import lt.vu.transitticket.chain.Fine
import lt.vu.transitticket.chain.FineStatus
import lt.vu.transitticket.chain.Role
import lt.vu.transitticket.ui.Ui
import lt.vu.transitticket.util.formatDateTime
import lt.vu.transitticket.util.shortAddress
import lt.vu.transitticket.util.toEth
import java.math.BigInteger

/** "0.001 ETH"; long-press shows the exact wei value. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EthText(wei: BigInteger, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    var exact by remember { mutableStateOf(false) }
    Text(
        if (exact) "$wei wei" else "${wei.toEth()} ETH",
        modifier.combinedClickable(onLongClickLabel = "Show exact wei", onClick = { exact = false }, onLongClick = { exact = !exact }),
        style = style,
    )
}

/** "0x3C44…93BC"; tap copies the full address. */
@Composable
fun AddressText(address: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Text(
        address.shortAddress(),
        modifier
            .minimumInteractiveComponentSize()
            .clickable(onClickLabel = "Copy address") {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("address", address))) }
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            },
        style = style,
        fontFamily = FontFamily.Monospace,
    )
}

private enum class ChipLook { OUTLINE, MUTED, FILLED, ERROR }

/** Text plus icon, never colour alone. */
@Composable
private fun LabelChip(label: String, icon: ImageVector, look: ChipLook) {
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when (look) {
        ChipLook.FILLED -> colors.primary to colors.onPrimary
        ChipLook.ERROR -> colors.errorContainer to colors.onErrorContainer
        ChipLook.MUTED -> Color.Transparent to colors.onSurfaceVariant
        ChipLook.OUTLINE -> Color.Transparent to colors.onSurface
    }
    Surface(
        shape = MaterialTheme.shapes.small, color = bg, contentColor = fg,
        border = if (bg == Color.Transparent) BorderStroke(1.dp, colors.outline) else null,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun StatusChip(status: DisplayStatus) = when (status) {
    DisplayStatus.PURCHASED -> LabelChip("Purchased", Icons.Outlined.Schedule, ChipLook.OUTLINE)
    DisplayStatus.ACTIVE -> LabelChip("Active", Icons.Outlined.CheckCircle, ChipLook.FILLED)
    DisplayStatus.EXPIRED -> LabelChip("Expired", Icons.Outlined.History, ChipLook.MUTED)
    DisplayStatus.REFUNDED -> LabelChip("Refunded", Icons.AutoMirrored.Outlined.Undo, ChipLook.OUTLINE)
    DisplayStatus.NONE -> LabelChip("Unknown", Icons.Outlined.Info, ChipLook.MUTED)
}

@Composable
fun StatusChip(status: FineStatus) = when (status) {
    FineStatus.ISSUED -> LabelChip("Issued", Icons.Outlined.Warning, ChipLook.ERROR)
    FineStatus.PAID -> LabelChip("Paid", Icons.Outlined.CheckCircle, ChipLook.FILLED)
    FineStatus.CANCELLED -> LabelChip("Cancelled", Icons.Outlined.Close, ChipLook.OUTLINE)
    FineStatus.NONE -> LabelChip("Unknown", Icons.Outlined.Info, ChipLook.MUTED)
}

@Composable
fun RoleChip(role: Role) = when (role) {
    Role.OPERATOR -> LabelChip("Operator", Icons.Outlined.AdminPanelSettings, ChipLook.FILLED)
    Role.INSPECTOR -> LabelChip("Inspector", Icons.Outlined.QrCodeScanner, ChipLook.FILLED)
    Role.PASSENGER -> LabelChip("Passenger", Icons.Outlined.Person, ChipLook.OUTLINE)
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String) = Column(
    Modifier.fillMaxWidth().padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(icon, contentDescription = null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

/** An error or warning line with an optional action. Used for load errors and the header banners. */
@Composable
fun ErrorBanner(message: String, actionLabel: String? = null, onAction: () -> Unit = {}, modifier: Modifier = Modifier) = Surface(
    color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
    shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth(),
) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null)
        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
fun LoadingBox() = Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

/** Used before every action that sends ETH or cannot be undone. */
@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

/** Supporting text that says why the buttons above it are disabled. */
@Composable
fun DisabledReason(busy: Boolean, reason: String? = null) {
    val text = reason ?: if (busy) "Wait for the current transaction to finish." else return
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** QR scanner button for address fields; strips an "ethereum:" URI down to the address. */
@Composable
fun ScanButton(prompt: String, onScanned: (String) -> Unit) {
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { onScanned(it.removePrefix("ethereum:").substringBefore('@')) }
    }
    IconButton(onClick = {
        scan.launch(
            ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false)
        )
    }) { Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan QR code") }
}

/** Cards in 1 column on phones, 2–3 on tablets. */
@Composable
fun CardGrid(content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    columns = GridCells.Adaptive(minSize = 320.dp),
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content,
)

fun LazyGridScope.fullSpan(content: @Composable LazyGridItemScope.() -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }, content = content)

@Composable
fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))

/** Loading, error, empty and content states with pull to refresh. [content] must scroll (CardGrid does). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Refreshable(
    ui: Ui<T>,
    onRefresh: () -> Unit,
    isEmpty: (T) -> Boolean = { false },
    empty: @Composable () -> Unit = {},
    content: @Composable (T) -> Unit,
) = PullToRefreshBox(isRefreshing = ui.loading && ui.data != null, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
    val data = ui.data
    val scrollable = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    when {
        ui.error != null -> Column(scrollable) { ErrorBanner(ui.error, "Retry", onRefresh) }
        data == null -> Column(scrollable) { LoadingBox() }
        isEmpty(data) -> Column(scrollable) { empty() }
        else -> content(data)
    }
}

@Composable
fun FineCard(f: Fine, actions: @Composable RowScope.() -> Unit = {}) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Fine #${f.id}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusChip(f.status)
        }
        EthText(f.amountWei, style = MaterialTheme.typography.bodyLarge)
        Text("Issued ${formatDateTime(f.issuedAt)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LabeledAddress("Passenger", f.passenger)
        LabeledAddress("Inspector", f.inspector)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
fun LabeledAddress(label: String, address: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text("$label: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AddressText(address, style = MaterialTheme.typography.bodyMedium)
}

/** Shown instead of the tabs while there is nothing to act on. */
@Composable
fun CenteredPrompt(icon: ImageVector, text: String, buttonLabel: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
) {
    Icon(icon, contentDescription = null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    androidx.compose.material3.Button(onClick = onClick) { Text(buttonLabel) }
}

@Composable
fun CardColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Card(modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

val errorCardColors @Composable get() = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
)

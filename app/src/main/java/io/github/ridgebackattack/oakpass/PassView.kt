package io.github.ridgebackattack.oakpass

import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private class PassColors(val bg: Color, val fg: Color, val label: Color)

private fun colorsFor(card: Card, pass: Pass?): PassColors {
    val bgArgb = pass?.background ?: CardColors.of(card)
    val fg = Color(pass?.foreground ?: CardColors.onColor(bgArgb))
    val label = pass?.labelColor?.let { Color(it) } ?: fg.copy(alpha = 0.72f)
    return PassColors(Color(bgArgb), fg, label)
}

/** Vorderseite einer Karte: Ticket im Apple-Wallet-Aufbau oder eigene Karte. */
@Composable
fun CardFront(card: Card, pass: Pass?, onBarcode: () -> Unit) {
    val col = colorsFor(card, pass)
    val shape = RoundedCornerShape(22.dp)
    val border = if (CardColors.isLight(CardColors.of(card)) || (pass?.background?.let { CardColors.isLight(it) } == true))
        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier
    val bgImage = rememberPng(pass?.images?.get("background"))
    Box(Modifier.fillMaxWidth().clip(shape).then(border).background(col.bg)) {
        if (bgImage != null) {
            Image(bgImage, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.35f, modifier = Modifier.matchParentSize())
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (pass != null) PassBody(card, pass, col) else OwnBody(card, col)
            StampRow(card, col.fg)
            if (card.format != Barcodes.NONE && card.number.isNotEmpty()) {
                val footer = rememberPng(pass?.images?.get("footer"))
                if (footer != null) Image(footer, contentDescription = null, modifier = Modifier.fillMaxWidth().height(22.dp), contentScale = ContentScale.Fit)
                BarcodeBox(card, Modifier.fillMaxWidth(), onClick = onBarcode)
            } else if (card.number.isNotBlank() && Barcodes.printable(card.number)) {
                Text(card.number, color = col.fg, style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
}

@Composable
private fun OwnBody(card: Card, col: PassColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (card.logo != null) {
            LogoBox(card.logo, 48.dp) { Icon(categoryIcon(card), contentDescription = null, modifier = Modifier.size(26.dp)) }
            Spacer(Modifier.width(12.dp))
        } else {
            Icon(categoryIcon(card), contentDescription = null, tint = col.fg, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(card.displayName, color = col.fg, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.issuer.isNotBlank() && card.issuer != card.displayName) {
                Text(card.issuer, color = col.label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    val facts = listOfNotNull(
        card.balance.takeIf { it.isNotBlank() }?.let { str(R.string.balance) to it },
        card.eventAt?.let { str(R.string.event_time) to formatDateTime(it) },
        card.seat.takeIf { it.isNotBlank() }?.let { str(R.string.seat) to it },
        card.expiresAt?.let { str(R.string.valid_until) to formatDate(it) },
    )
    if (facts.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        facts.forEach { (l, v) -> FieldCell(l, v, col, Modifier.weight(1f), big = false) }
    }
}

@Composable
private fun PassBody(card: Card, pass: Pass, col: PassColors) {
    val logo = rememberPng(pass.images["logo"])
    // Kopfzeile: Logo, Logo-Text, Kopffelder
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (card.logo != null) {
            LogoBox(card.logo, 40.dp)
            Spacer(Modifier.width(10.dp))
        } else if (logo != null) {
            Image(logo, contentDescription = pass.organization, modifier = Modifier.height(34.dp).widthIn(max = 150.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            pass.logoText ?: if (logo == null) card.displayName else "",
            color = col.fg, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        pass.header.forEach { f -> FieldCell(f.label, f.value, col, Modifier.padding(start = 12.dp).widthIn(max = 140.dp), alignEnd = true, big = false) }
    }

    val strip = rememberPng(pass.images["strip"])
    val thumb = rememberPng(pass.images["thumbnail"])
    when {
        pass.style == "boardingPass" && pass.primary.size >= 2 -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FieldCell(pass.primary[0].label, pass.primary[0].value, col, Modifier.weight(1f), big = true)
                transitIcon(pass.transitType)?.let { Icon(it, contentDescription = null, tint = col.fg, modifier = Modifier.padding(horizontal = 8.dp).size(30.dp)) }
                FieldCell(pass.primary[1].label, pass.primary[1].value, col, Modifier.weight(1f), big = true, alignEnd = true)
            }
        }
        strip != null -> {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))) {
                Image(strip, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio((strip.width.toFloat() / strip.height).coerceIn(1.5f, 5f)))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    pass.primary.forEach { f -> FieldCell(f.label, f.value, col, Modifier, big = true) }
                }
            }
        }
        else -> Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                pass.primary.forEach { f -> FieldCell(f.label, f.value, col, Modifier, big = true) }
            }
            if (thumb != null) Image(thumb, contentDescription = null, modifier = Modifier.padding(start = 12.dp).size(72.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
        }
    }
    FieldRow(pass.secondary, col)
    FieldRow(pass.auxiliary, col)
    if (pass.voided) {
        Text(
            str(R.string.pass_voided), color = col.fg, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x55B3261E)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun FieldRow(fields: List<PassField>, col: PassColors) {
    if (fields.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        fields.forEachIndexed { i, f ->
            val end = f.alignment == "PKTextAlignmentRight" || (fields.size > 1 && i == fields.lastIndex && f.alignment == null)
            FieldCell(f.label, f.value, col, Modifier.weight(1f), big = false, alignEnd = end)
        }
    }
}

@Composable
private fun FieldCell(label: String, value: String, col: PassColors, modifier: Modifier, big: Boolean, alignEnd: Boolean = false) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        if (label.isNotBlank()) Text(label.uppercase(), color = col.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value, color = col.fg, maxLines = if (big) 2 else 3, overflow = TextOverflow.Ellipsis,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        )
    }
}

/** Barcode im Vollbild auf Weiß; Strichcodes quer für mehr Breite. Bei Stapeln: wischen zum nächsten Ticket. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BarcodeFullscreen(cards: List<Card>, startId: String, onDismiss: () -> Unit) {
    if (cards.isEmpty()) return
    val start = cards.indexOfFirst { it.id == startId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { cards.size }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                FullscreenCode(cards[page], onDismiss)
            }
            if (cards.size > 1) {
                Text(
                    memberTitle(cards, pager.currentPage), color = Color.Black, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp, start = 16.dp, end = 16.dp),
                )
                Text(
                    str(R.string.stack_swipe), color = Color(0xFF555555), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun FullscreenCode(card: Card, onDismiss: () -> Unit) {
    val others = card.otherCodes
    // 0 = Hauptcode (ggf. zusammen mit derselben Nummer als Strichcode), 1… = weitere Codes vom Ticket
    var view by remember(card.id) { mutableIntStateOf(0) }
    val shown = if (view == 0 || view > others.size) AltCode(card.number, card.format, card.encoding) else others[view - 1]
    val twin = if (view == 0) card.twinCode else null
    val bmp = remember(shown) { Barcodes.render(shown.number, shown.format, shown.encoding)?.asImageBitmap() }
    val twinBmp = remember(twin) { twin?.let { Barcodes.render(it.number, it.format, it.encoding)?.asImageBitmap() } }
    val caption = if (view == 0) card.altText.ifBlank { if (Barcodes.printable(card.number)) card.number else "" }
    else if (Barcodes.printable(shown.number)) shown.number else ""
    BoxWithConstraints(Modifier.fillMaxSize().clickableNoRipple(onDismiss), contentAlignment = Alignment.Center) {
        val length = if (others.isNotEmpty()) 0.66f else 0.82f
        val side = if (maxWidth < maxHeight) maxWidth * 0.9f else maxHeight * 0.8f
        val pairSide = minOf(maxWidth * 0.72f, maxHeight * 0.4f)
        val pairW = maxWidth * 0.92f
        val pairH = maxHeight * 0.15f
        val rotW = maxHeight * length
        val rotH = maxWidth * 0.45f
        if (bmp == null) {
            Text(card.displayName, color = Color.Black)
        } else if (twinBmp != null) {
            val square = if (Barcodes.isSquare(shown.format)) bmp else twinBmp
            val linear = if (Barcodes.isSquare(shown.format)) twinBmp else bmp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(square, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.size(pairSide))
                Spacer(Modifier.height(28.dp))
                Image(
                    linear, contentDescription = null, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None,
                    modifier = Modifier.width(pairW).height(pairH),
                )
                if (caption.isNotBlank()) Text(caption, color = Color.Black, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            }
        } else if (Barcodes.isLinear(shown.format)) {
            Image(
                bmp, contentDescription = null, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None,
                modifier = Modifier.requiredSize(width = rotW, height = rotH).rotate(90f),
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    bmp, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None,
                    modifier = Modifier.widthIn(max = side).fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height),
                )
                if (caption.isNotBlank()) Text(caption, color = Color.Black, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            }
        }
        if (others.isNotEmpty()) {
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (view > 0) Text(
                    str(R.string.code_alt_hint, view, others.size), color = Color(0xFF555555),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 6.dp),
                )
                OutlinedButton(onClick = { view = (view + 1) % (others.size + 1) }) {
                    Text(str(if (view == others.size) R.string.code_main else R.string.code_other), color = Color.Black)
                }
            }
        }
    }
}

/** Foto im Vollbild (Vorder-/Rückseite einer Karte). */
@Composable
fun PhotoFullscreen(name: String, onDismiss: () -> Unit) {
    val img = rememberFileImage(name, 2400) ?: return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickableNoRipple(onDismiss), contentAlignment = Alignment.Center) {
            Image(img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 2000.dp))
        }
    }
}

@Composable
fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return this.clickable(interactionSource = source, indication = null, onClick = onClick)
}

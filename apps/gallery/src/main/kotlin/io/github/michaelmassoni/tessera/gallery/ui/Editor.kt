package io.github.michaelmassoni.tessera.gallery.ui

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import io.github.michaelmassoni.tessera.gallery.R
import io.github.michaelmassoni.tessera.gallery.data.MarkPainter
import io.github.michaelmassoni.tessera.gallery.engine.Adjustments
import io.github.michaelmassoni.tessera.gallery.engine.Affine
import io.github.michaelmassoni.tessera.gallery.engine.AutoEnhance
import io.github.michaelmassoni.tessera.gallery.engine.EditColor
import io.github.michaelmassoni.tessera.gallery.engine.EditGeometry
import io.github.michaelmassoni.tessera.gallery.engine.EditHistory
import io.github.michaelmassoni.tessera.gallery.engine.EditState
import io.github.michaelmassoni.tessera.gallery.engine.Ink
import io.github.michaelmassoni.tessera.gallery.engine.InkSize
import io.github.michaelmassoni.tessera.gallery.engine.Mark
import io.github.michaelmassoni.tessera.gallery.engine.Markup
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import io.github.michaelmassoni.tessera.gallery.engine.NormRect
import io.github.michaelmassoni.tessera.gallery.engine.Pt
import io.github.michaelmassoni.tessera.gallery.engine.Ratio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the editor needs from the app: decoding, saving, and handing off to another editor. */
interface EditorActions {
    /** The photo at preview size, upright. Blocking. */
    fun preview(item: MediaItem): Bitmap

    fun histogram(bitmap: Bitmap): IntArray

    /** Saves a copy next to the original; [onDone] gets whether it worked. */
    fun saveCopy(
        item: MediaItem,
        state: EditState,
        onDone: (Boolean) -> Unit,
    )

    /** Replaces the original once the system has asked the user; [onDone] gets whether it worked. */
    fun overwrite(
        item: MediaItem,
        state: EditState,
        onDone: (Boolean) -> Unit,
    )

    /** Whether Save over original is offered: only for photos in MediaStore. */
    fun canOverwrite(item: MediaItem): Boolean = true

    fun canEditElsewhere(item: MediaItem): Boolean

    fun editElsewhere(item: MediaItem)
}

private enum class Mode { Crop, Adjust, Markup }

/** What a finger on the photo is doing in Markup. */
private sealed interface MarkDrag {
    data class Draw(
        val points: List<Pt>,
    ) : MarkDrag

    data class Shape(
        val from: Pt,
    ) : MarkDrag

    data class Move(
        val index: Int,
        val from: Pt,
        val original: Mark,
    ) : MarkDrag

    data class Handle(
        val index: Int,
        val handle: Int,
    ) : MarkDrag

    data class Erase(
        val last: Pt,
    ) : MarkDrag

    /** The Text tool: a tap places text. */
    data object Tap : MarkDrag
}

private enum class Slide(
    val label: Int,
) {
    Brightness(R.string.edit_brightness),
    Contrast(R.string.edit_contrast),
    Saturation(R.string.edit_saturation),
    Warmth(R.string.edit_warmth),
    ;

    fun get(a: Adjustments) =
        when (this) {
            Brightness -> a.brightness
            Contrast -> a.contrast
            Saturation -> a.saturation
            Warmth -> a.warmth
        }

    fun set(
        a: Adjustments,
        v: Float,
    ) = when (this) {
        Brightness -> a.copy(brightness = v)
        Contrast -> a.copy(contrast = v)
        Saturation -> a.copy(saturation = v)
        Warmth -> a.copy(warmth = v)
    }
}

/**
 * Crop, rotate, straighten and adjust a photo. Changes are a list of [EditState]s (for undo);
 * while a drag or slider moves, the change is shown live and added to the list when it ends.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Editor(
    item: MediaItem,
    actions: EditorActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    startInMarkup: Boolean = false,
) {
    var history by rememberSaveable(stateSaver = HistorySaver) { mutableStateOf(EditHistory()) }
    var live by remember { mutableStateOf<EditState?>(null) }
    var mode by rememberSaveable { mutableStateOf(if (startInMarkup) Mode.Markup else Mode.Crop) }
    var tool by rememberSaveable { mutableStateOf(MarkupTool.Pen) }
    var ink by rememberSaveable { mutableStateOf(Ink.Red) }
    var inkSize by rememberSaveable { mutableStateOf(InkSize.Medium) }
    var pixelate by rememberSaveable { mutableStateOf(false) }
    // The selected mark, by its place in the current state's marks.
    var selected by remember { mutableStateOf<Int?>(null) }
    var drag by remember { mutableStateOf<MarkDrag?>(null) }
    // Text being placed at a point, or edited (by index).
    var textAt by remember { mutableStateOf<Pt?>(null) }
    var textEditing by remember { mutableStateOf<Int?>(null) }
    // Markup's pinch zoom (1 = the whole photo) and pan, in view pixels.
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var slide by rememberSaveable { mutableStateOf(Slide.Brightness) }
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, item.id, item.uri) {
        value =
            withContext(Dispatchers.IO) {
                runCatching { actions.preview(item) }.onFailure { failed = true }.getOrNull()
            }
    }
    val current = history.current
    val shown = live ?: current

    fun push(state: EditState) {
        history = history.push(state)
        live = null
    }

    fun go(next: EditHistory) {
        history = next
        live = null
        selected = null
    }
    val aspect =
        bitmap?.let { b -> EditGeometry.frame(b.width, b.height, shown.quarterTurns).let { (w, h) -> w.toFloat() / h } } ?: 1f

    fun withMark(
        marks: List<Mark>,
        index: Int,
        mark: Mark,
    ) = marks.toMutableList().also { it[index] = mark }

    fun newShape(
        from: Pt,
        to: Pt,
    ): Mark =
        when (tool) {
            MarkupTool.Arrow -> Mark.Arrow(from, to, ink, inkSize, 1f / zoom)
            MarkupTool.Redact -> Mark.Redact(Markup.rect(from, to), pixelate = pixelate)
            else -> Mark.Box(Markup.rect(from, to), ink, inkSize, 1f / zoom)
        }

    fun stroke(points: List<Pt>) = Mark.Stroke(points, ink, inkSize, highlighter = tool == MarkupTool.Highlighter, scale = 1f / zoom)
    val markup =
        object : MarkupInput {
            override fun down(p: Pt) {
                val marks = current.marks
                val sel = selected?.let { marks.getOrNull(it) }
                val handle = sel?.let { Markup.handleAt(it, p, aspect, Markup.TOUCH / zoom) }
                drag =
                    when {
                        sel != null && handle != null -> MarkDrag.Handle(selected!!, handle)
                        sel != null && Markup.hit(marks, p, aspect, Markup.TOUCH / zoom) == selected -> MarkDrag.Move(selected!!, p, sel)
                        tool == MarkupTool.Pen || tool == MarkupTool.Highlighter -> MarkDrag.Draw(listOf(p))
                        tool == MarkupTool.Eraser -> MarkDrag.Erase(p)
                        tool == MarkupTool.Text -> MarkDrag.Tap
                        else -> MarkDrag.Shape(p)
                    }
            }

            override fun move(p: Pt) {
                val marks = current.marks
                live =
                    when (val d = drag) {
                        is MarkDrag.Draw -> {
                            drag = MarkDrag.Draw(d.points + p)
                            current.copy(marks = marks + stroke(d.points + p))
                        }

                        is MarkDrag.Shape -> {
                            selected = null
                            current.copy(marks = marks + newShape(d.from, p))
                        }

                        is MarkDrag.Move -> {
                            current.copy(marks = withMark(marks, d.index, Markup.move(d.original, p.x - d.from.x, p.y - d.from.y)))
                        }

                        is MarkDrag.Handle -> {
                            current.copy(marks = withMark(marks, d.index, Markup.dragHandle(marks[d.index], d.handle, p)))
                        }

                        is MarkDrag.Erase -> {
                            selected = null
                            drag = MarkDrag.Erase(p)
                            val base = live ?: current
                            base.copy(marks = Markup.erase(base.marks, d.last, p, aspect, Markup.TOUCH / zoom))
                        }

                        MarkDrag.Tap, null -> {
                            live
                        }
                    }
            }

            override fun up(
                moved: Boolean,
                p: Pt,
            ) {
                val d = drag
                drag = null
                if (moved) {
                    when (d) {
                        is MarkDrag.Draw -> {
                            selected = null
                            push(current.copy(marks = current.marks + stroke(Markup.simplify(d.points, aspect))))
                        }

                        is MarkDrag.Shape -> {
                            live?.let { push(it) }
                        }

                        else -> {
                            live?.let(::push)
                        }
                    }
                    live = null
                    return
                }
                live = null
                val hit = Markup.hit(current.marks, p, aspect, Markup.TOUCH / zoom)
                when {
                    hit != null && hit == selected -> {
                        if (current.marks[hit] is Mark.Text) textEditing = hit
                    }

                    hit != null -> {
                        selected = hit
                    }

                    selected != null -> {
                        selected = null
                    }

                    tool == MarkupTool.Text -> {
                        textAt = p
                    }

                    tool == MarkupTool.Pen || tool == MarkupTool.Highlighter -> {
                        push(current.copy(marks = current.marks + stroke(listOf(p))))
                    }

                    tool == MarkupTool.Eraser -> {
                        push(current.copy(marks = Markup.erase(current.marks, p, p, aspect, Markup.TOUCH / zoom)))
                    }
                }
            }

            override fun cancel() {
                drag = null
                live = null
            }
        }
    val close = { if (current.isIdentity || saving) onClose() else confirmDiscard = true }
    BackHandler(onBack = close)

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(painterResource(DesignR.drawable.ic_close), contentDescription = stringResource(R.string.action_close_editor))
                    }
                },
                actions = {
                    IconButton(onClick = { go(history.undo()) }, enabled = history.canUndo && !saving) {
                        Icon(painterResource(DesignR.drawable.ic_undo), contentDescription = stringResource(R.string.edit_undo))
                    }
                    IconButton(onClick = { go(history.redo()) }, enabled = history.canRedo && !saving) {
                        Icon(painterResource(DesignR.drawable.ic_redo), contentDescription = stringResource(R.string.edit_redo))
                    }
                    Button(
                        onClick = {
                            saving = true
                            actions.saveCopy(item, current) { ok ->
                                saving = false
                                if (ok) onClose()
                            }
                        },
                        enabled = !current.isIdentity && !saving,
                    ) { Text(stringResource(R.string.edit_save_copy)) }
                    Box {
                        IconButton(onClick = { menu = true }, enabled = !saving) {
                            Icon(painterResource(DesignR.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (actions.canOverwrite(item)) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_save_over)) },
                                    enabled = !current.isIdentity,
                                    onClick = {
                                        menu = false
                                        saving = true
                                        actions.overwrite(item, current) { ok ->
                                            saving = false
                                            if (ok) onClose()
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edit_reset)) },
                                enabled = !current.isIdentity,
                                onClick = {
                                    menu = false
                                    selected = null
                                    push(EditState())
                                },
                            )
                            if (actions.canEditElsewhere(item)) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_elsewhere)) },
                                    onClick = {
                                        menu = false
                                        actions.editElsewhere(item)
                                    },
                                )
                            }
                        }
                    }
                },
            )

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val image = bitmap
                if (image == null && failed) {
                    Text(stringResource(R.string.edit_open_failed), style = MaterialTheme.typography.bodyLarge)
                } else if (image == null) {
                    LoadingIndicator()
                } else {
                    EditPreview(
                        image = image,
                        state =
                            if (comparing) {
                                EditState(
                                    quarterTurns = shown.quarterTurns,
                                    flipped = shown.flipped,
                                    straighten = shown.straighten,
                                    crop = shown.crop,
                                )
                            } else {
                                shown
                            },
                        cropping = mode == Mode.Crop,
                        markup = if (mode == Mode.Markup && !saving) markup else null,
                        zoom = if (mode == Mode.Markup) zoom else 1f,
                        pan = if (mode == Mode.Markup) pan else Offset.Zero,
                        onZoom = { z, o ->
                            zoom = z
                            pan = o
                        },
                        selected = selected?.let { shown.marks.getOrNull(it) }.takeIf { mode == Mode.Markup },
                        onCrop = { crop, done -> if (done) push(shown.copy(crop = crop)) else live = shown.copy(crop = crop) },
                        onCompare = { comparing = it },
                    )
                }
                if (saving) {
                    Surface(color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f), modifier = Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(
                    horizontal =
                        if (mode ==
                            Mode.Markup
                        ) {
                            8.dp
                        } else {
                            16.dp
                        },
                    vertical = 8.dp,
                ),
            ) {
                val aspect =
                    bitmap?.let { b ->
                        EditGeometry.frame(b.width, b.height, shown.quarterTurns).let { (w, h) -> w.toFloat() / h }
                    } ?: 1f
                if (mode == Mode.Crop) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Ratio.entries.forEach { r ->
                            FilterChip(
                                selected = shown.ratio == r,
                                onClick = { push(shown.copy(ratio = r, crop = EditGeometry.fit(r, aspect))) },
                                label = { Text(stringResource(r.label())) },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            val turned = shown.copy(quarterTurns = (shown.quarterTurns + 1) % 4)
                            val newAspect =
                                bitmap?.let { b ->
                                    EditGeometry.frame(b.width, b.height, turned.quarterTurns).let { (w, h) ->
                                        w.toFloat() /
                                            h
                                    }
                                }
                                    ?: 1f
                            push(
                                turned.copy(
                                    crop = EditGeometry.fit(shown.ratio, newAspect),
                                    marks = Markup.turn(shown.marks, shown.flipped),
                                ),
                            )
                        }) {
                            Icon(
                                painterResource(DesignR.drawable.ic_rotate_right),
                                contentDescription = stringResource(R.string.edit_rotate),
                            )
                        }
                        IconButton(onClick = {
                            val c = shown.crop
                            push(
                                shown.copy(
                                    flipped = !shown.flipped,
                                    crop = NormRect(1f - c.right, c.top, 1f - c.left, c.bottom),
                                    marks = Markup.flip(shown.marks),
                                ),
                            )
                        }) { Icon(painterResource(DesignR.drawable.ic_flip), contentDescription = stringResource(R.string.edit_flip)) }
                        val label = stringResource(R.string.edit_straighten_value, shown.straighten.roundToInt())
                        EditSlider(
                            value = shown.straighten,
                            onChange = { live = shown.copy(straighten = it) },
                            onFinished = { live?.let(::push) },
                            range = -EditGeometry.MAX_STRAIGHTEN..EditGeometry.MAX_STRAIGHTEN,
                            modifier = Modifier.weight(1f).semantics { contentDescription = label },
                        )
                        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(56.dp).padding(start = 8.dp))
                    }
                } else if (mode == Mode.Markup) {
                    val index = selected
                    val sel = index?.let { current.marks.getOrNull(it) }
                    val style = sel?.let { Markup.style(it) }

                    // With a mark selected, the options change it; otherwise they're what the next mark gets.
                    fun change(mark: Mark) {
                        if (index != null) push(current.copy(marks = withMark(current.marks, index, mark)))
                    }
                    MarkupBar(
                        tool = tool,
                        ink = style?.first ?: ink,
                        size = style?.second ?: inkSize,
                        pixelate = (sel as? Mark.Redact)?.pixelate ?: pixelate,
                        options =
                            when {
                                sel is Mark.Redact -> MarkupOptions.Redact
                                sel != null -> MarkupOptions.Ink
                                else -> tool.options
                            },
                        selecting = sel != null,
                        onTool = {
                            tool = it
                            selected = null
                        },
                        onInk = { i -> if (sel != null) change(Markup.restyle(sel, ink = i)) else ink = i },
                        onSize = { z -> if (sel != null) change(Markup.restyle(sel, size = z)) else inkSize = z },
                        onPixelate = { on -> if (sel is Mark.Redact) change(sel.copy(pixelate = on)) else pixelate = on },
                        onDelete = {
                            if (index != null) push(current.copy(marks = current.marks.filterIndexed { n, _ -> n != index }))
                            selected = null
                        },
                    )
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { bitmap?.let { push(shown.copy(adjust = AutoEnhance.from(actions.histogram(it)))) } },
                            label = { Text(stringResource(R.string.edit_auto)) },
                            leadingIcon = { Icon(painterResource(DesignR.drawable.ic_auto_fix_high), contentDescription = null) },
                        )
                        Slide.entries.forEach { s ->
                            FilterChip(selected = slide == s, onClick = { slide = s }, label = { Text(stringResource(s.label)) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val value = slide.get(shown.adjust)
                        val label = "${stringResource(slide.label)} ${(value * 100).roundToInt()}"
                        EditSlider(
                            value = value,
                            onChange = { live = shown.copy(adjust = slide.set(shown.adjust, it)) },
                            onFinished = { live?.let(::push) },
                            range = -1f..1f,
                            modifier = Modifier.weight(1f).semantics { contentDescription = label },
                        )
                        Text(
                            "${(value * 100).roundToInt()}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(48.dp).padding(start = 8.dp),
                        )
                    }
                }
                val modes =
                    listOf(
                        Mode.Crop to R.string.edit_mode_crop,
                        Mode.Adjust to R.string.edit_mode_adjust,
                        Mode.Markup to R.string.edit_mode_markup,
                    )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    modes.forEachIndexed { i, (m, label) ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = {
                                mode = m
                                zoom = 1f
                                pan = Offset.Zero
                                selected = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            icon = {
                                Icon(
                                    painterResource(
                                        when (m) {
                                            Mode.Crop -> DesignR.drawable.ic_crop
                                            Mode.Adjust -> DesignR.drawable.ic_tune
                                            Mode.Markup -> DesignR.drawable.ic_draw
                                        },
                                    ),
                                    contentDescription = null,
                                )
                            },
                        ) { Text(stringResource(label)) }
                    }
                }
            }
        }
    }

    if (textAt != null || textEditing != null) {
        val editing = textEditing?.let { current.marks.getOrNull(it) as? Mark.Text }
        MarkupTextDialog(
            initial = editing?.text.orEmpty(),
            onDone = { words ->
                val at = textAt
                val index = textEditing
                when {
                    index != null && editing != null -> {
                        push(
                            current.copy(
                                marks =
                                    if (words.isBlank()) {
                                        current.marks.filterIndexed { n, _ -> n != index }
                                    } else {
                                        withMark(current.marks, index, editing.copy(text = words))
                                    },
                            ),
                        )
                    }

                    at != null && words.isNotBlank() -> {
                        push(current.copy(marks = current.marks + Mark.Text(at, words, ink, inkSize, 1f / zoom)))
                    }
                }
                if (words.isBlank()) selected = null
                textAt = null
                textEditing = null
            },
            onDismiss = {
                textAt = null
                textEditing = null
            },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.edit_discard_title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.edit_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.edit_keep_editing)) } },
        )
    }
}

private fun Ratio.label() =
    when (this) {
        Ratio.Free -> R.string.ratio_free
        Ratio.Original -> R.string.ratio_original
        Ratio.Square -> R.string.ratio_square
        Ratio.FourThree -> R.string.ratio_4_3
        Ratio.ThreeTwo -> R.string.ratio_3_2
        Ratio.SixteenNine -> R.string.ratio_16_9
    }

/**
 * The photo with [state] applied. Cropping shows the whole straightened frame with the crop on
 * top (drag its corners, edges or middle); otherwise the cropped result, where pressing and
 * holding shows it without the colour changes.
 */
@Composable
private fun EditPreview(
    image: Bitmap,
    state: EditState,
    cropping: Boolean,
    onCrop: (NormRect, Boolean) -> Unit,
    onCompare: (Boolean) -> Unit,
    markup: MarkupInput? = null,
    selected: Mark? = null,
    zoom: Float = 1f,
    pan: Offset = Offset.Zero,
    onZoom: (Float, Offset) -> Unit = { _, _ -> },
) {
    val touch = with(LocalDensity.current) { 28.dp.toPx() }
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp)) {
        val viewW = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()
        val (frameW, frameH) =
            EditGeometry.frame(image.width, image.height, state.quarterTurns).let { (w, h) ->
                w.toFloat() to h.toFloat()
            }
        val (base, contentW, contentH) =
            if (cropping) {
                Triple(EditGeometry.toFrame(image.width, image.height, state), frameW, frameH)
            } else {
                val (t, size) = EditGeometry.toOutput(image.width, image.height, state)
                Triple(t, size.first.toFloat(), size.second.toFloat())
            }
        val scale = min(viewW / contentW, viewH / contentH)
        val left = (viewW - contentW * scale) / 2
        val top = (viewH - contentH * scale) / 2
        // Markup's pinch zoom, on top of fitting the photo to the view.
        val zoomed = Affine.scale(zoom).then(Affine.translate(pan.x, pan.y))
        val toView = base.then(Affine.scale(scale)).then(Affine.translate(left, top)).then(zoomed)
        val paint =
            remember(state.adjust) {
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                    if (!state.adjust.isIdentity) colorFilter = ColorMatrixColorFilter(ColorMatrix(EditColor.matrix(state.adjust)))
                }
            }
        // Frame pixels to view pixels, for the marks: they sit on the frame, before the crop.
        val frameToView =
            (if (cropping) Affine() else Affine.translate(-state.crop.left * frameW, -state.crop.top * frameH))
                .then(Affine.scale(scale))
                .then(Affine.translate(left, top))
                .then(zoomed)
        val toPt by rememberUpdatedState { touch: Offset ->
            val o = (touch - pan) / zoom
            val fx = (o.x - left) / scale + (if (cropping) 0f else state.crop.left * frameW)
            val fy = (o.y - top) / scale + (if (cropping) 0f else state.crop.top * frameH)
            Pt(fx / frameW, fy / frameH)
        }
        val painter = remember(frameW, frameH) { MarkPainter(frameW, frameH) }
        // The gesture outlives recompositions; it reaches the current handler through here.
        val input by rememberUpdatedState(markup)

        /**
         * [from] zoomed by [factor] around [centroid] and moved by [moved], keeping the photo in view.
         * The gesture keeps its own running zoom, so events between frames aren't lost.
         */
        fun transform(
            from: Pair<Float, Offset>,
            centroid: Offset,
            moved: Offset,
            factor: Float,
        ): Pair<Float, Offset> {
            val (oldZoom, oldPan) = from
            val z = (oldZoom * factor).coerceIn(1f, MAX_ZOOM)
            // The point under the fingers stays under them.
            var o = centroid - (centroid - oldPan) * (z / oldZoom) + moved

            fun clamp(
                at: Float,
                start: Float,
                length: Float,
                view: Float,
            ): Float {
                val shown = length * z
                // Smaller than the view: centred. Larger: no gap at either edge.
                return if (shown <= view) (view - shown) / 2 - start * z else at.coerceIn(view - (start + length) * z, -start * z)
            }
            o = Offset(clamp(o.x, left, contentW * scale, viewW), clamp(o.y, top, contentH * scale, viewH))
            onZoom(z, o)
            return z to o
        }
        val transformer by rememberUpdatedState(::transform)
        val view by rememberUpdatedState(zoom to pan)
        val density = LocalDensity.current.density
        // The crop frame in view pixels.
        val c = state.crop
        val cropLeft = left + c.left * frameW * scale
        val cropTop = top + c.top * frameH * scale
        val cropRight = left + c.right * frameW * scale
        val cropBottom = top + c.bottom * frameH * scale
        var handle by remember { mutableStateOf<EditGeometry.Handle?>(null) }
        var rect by remember { mutableStateOf(c) }
        // The gesture handler outlives recompositions; it reads the current frame and state from here.
        val bounds by rememberUpdatedState(floatArrayOf(cropLeft, cropTop, cropRight, cropBottom))
        val latest by rememberUpdatedState(state)
        val gestures =
            if (markup != null) {
                Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val markup = input ?: return@awaitEachGesture
                        markup.down(toPt(down.position))
                        var moved = false
                        var done = false
                        // A second finger turns the gesture into zooming until every finger lifts.
                        var zooming = false
                        var running = view
                        while (!done) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (!zooming && pressed >= 2) {
                                zooming = true
                                markup.cancel()
                                running = view
                            }
                            if (zooming) {
                                if (pressed >= 2) {
                                    running = transformer(running, event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
                                }
                                event.changes.forEach { it.consume() }
                                done = pressed == 0
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            when {
                                change == null -> {
                                    markup.cancel()
                                    done = true
                                }

                                !change.pressed -> {
                                    markup.up(moved, toPt(change.position))
                                    done = true
                                }

                                else -> {
                                    if (!moved &&
                                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                    ) {
                                        moved = true
                                    }
                                    if (moved) {
                                        change.consume()
                                        markup.move(toPt(change.position))
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (cropping) {
                Modifier.pointerInput(state.quarterTurns, state.ratio, scale) {
                    detectDragGestures(
                        onDragStart = { p ->
                            rect = latest.crop
                            handle = pickHandle(p, bounds[0], bounds[1], bounds[2], bounds[3], touch)
                        },
                        onDrag = { change, amount ->
                            val h = handle ?: return@detectDragGestures
                            change.consume()
                            rect =
                                EditGeometry.drag(
                                    rect,
                                    h,
                                    amount.x / (frameW * scale),
                                    amount.y / (frameH * scale),
                                    latest.ratio,
                                    frameW / frameH,
                                )
                            onCrop(rect, false)
                        },
                        onDragEnd = {
                            if (handle != null) onCrop(rect, true)
                            handle = null
                        },
                    )
                }
            } else {
                Modifier.pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        onCompare(true)
                        tryAwaitRelease()
                        onCompare(false)
                    })
                }
            }
        Canvas(Modifier.fillMaxSize().clipToBounds().then(gestures)) {
            drawIntoCanvas { canvas ->
                val n = canvas.nativeCanvas
                n.withSave {
                    // Straightening turns the photo past the frame's edges; only the frame shows.
                    clipRect(
                        left * zoom + pan.x,
                        top * zoom + pan.y,
                        (left + contentW * scale) * zoom + pan.x,
                        (top + contentH * scale) * zoom + pan.y,
                    )
                    drawBitmap(image, Matrix().apply { setValues(toView.values()) }, paint)
                    if (state.marks.isNotEmpty() || selected != null) {
                        concat(Matrix().apply { setValues(frameToView.values()) })
                        val toFrame = EditGeometry.toFrame(image.width, image.height, state)
                        painter.draw(this, state.marks, image, toFrame, paint)
                        selected?.let { painter.selection(this, it, frameW / frameH, scheme.primary.toArgb(), density / (scale * zoom)) }
                    }
                }
            }
            if (cropping) {
                val dim = Color.Black.copy(alpha = 0.55f)
                drawRect(dim, Offset(left, top), Size(contentW * scale, cropTop - top))
                drawRect(dim, Offset(left, cropBottom), Size(contentW * scale, top + contentH * scale - cropBottom))
                drawRect(dim, Offset(left, cropTop), Size(cropLeft - left, cropBottom - cropTop))
                drawRect(dim, Offset(cropRight, cropTop), Size(left + contentW * scale - cropRight, cropBottom - cropTop))
                val w = cropRight - cropLeft
                val h = cropBottom - cropTop
                val thirds = Color.White.copy(alpha = 0.5f)
                for (i in 1..2) {
                    drawLine(thirds, Offset(cropLeft + w * i / 3, cropTop), Offset(cropLeft + w * i / 3, cropBottom), 1.dp.toPx())
                    drawLine(thirds, Offset(cropLeft, cropTop + h * i / 3), Offset(cropRight, cropTop + h * i / 3), 1.dp.toPx())
                }
                drawRect(Color.White, Offset(cropLeft, cropTop), Size(w, h), style = Stroke(1.5.dp.toPx()))
                val len = 20.dp.toPx()
                val stroke = 4.dp.toPx()
                for ((x, y) in listOf(cropLeft to cropTop, cropRight to cropTop, cropLeft to cropBottom, cropRight to cropBottom)) {
                    val sx = if (x == cropLeft) 1f else -1f
                    val sy = if (y == cropTop) 1f else -1f
                    drawLine(scheme.primary, Offset(x, y), Offset(x + sx * len, y), stroke)
                    drawLine(scheme.primary, Offset(x, y), Offset(x, y + sy * len), stroke)
                }
            }
        }
    }
}

/** The crop handle nearest [p]: a corner, then an edge, then the middle (move). */
private fun pickHandle(
    p: Offset,
    l: Float,
    t: Float,
    r: Float,
    b: Float,
    touch: Float,
): EditGeometry.Handle? {
    val nearL = abs(p.x - l) < touch
    val nearR = abs(p.x - r) < touch
    val nearT = abs(p.y - t) < touch
    val nearB = abs(p.y - b) < touch
    val inX = p.x in (l - touch)..(r + touch)
    val inY = p.y in (t - touch)..(b + touch)
    return when {
        nearL && nearT -> EditGeometry.Handle.TopLeft
        nearR && nearT -> EditGeometry.Handle.TopRight
        nearL && nearB -> EditGeometry.Handle.BottomLeft
        nearR && nearB -> EditGeometry.Handle.BottomRight
        nearL && inY -> EditGeometry.Handle.Left
        nearR && inY -> EditGeometry.Handle.Right
        nearT && inX -> EditGeometry.Handle.Top
        nearB && inX -> EditGeometry.Handle.Bottom
        p.x in l..r && p.y in t..b -> EditGeometry.Handle.Move
        else -> null
    }
}

/**
 * The edit history survives rotation, as JSON. A long markup history can outgrow what a saved
 * state may hold, so past [MAX_SAVED] characters only the current state is kept.
 */
private val HistorySaver =
    Saver<EditHistory, String>(
        save = { h ->
            Json.encodeToString(h).takeIf { it.length <= MAX_SAVED } ?: Json.encodeToString(EditHistory(listOf(h.current)))
        },
        restore = { runCatching { Json.decodeFromString<EditHistory>(it) }.getOrNull() },
    )

private const val MAX_SAVED = 200_000

/** How far Markup zooms in. */
private const val MAX_ZOOM = 8f

/** Touches on the photo in Markup, as points on the frame. */
interface MarkupInput {
    fun down(p: Pt)

    fun move(p: Pt)

    fun up(
        moved: Boolean,
        p: Pt,
    )

    fun cancel()
}

/** A slider that follows [value] from outside (undo, Auto, Reset) while still being draggable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value
    Slider(state = state, onValueChange = onChange, onValueChangeFinished = onFinished, modifier = modifier)
}

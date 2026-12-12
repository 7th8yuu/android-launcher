package com.example.mylauncher

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Màn hình chính dạng bàn bida 9:16: mỗi ứng dụng là một viên bi (icon app), vật lý do [PoolEngine] mô phỏng.
 *
 * Cách chơi:
 *  - Chạm / kéo trên bàn để ngắm (đường ngắm hiện điểm chạm và hướng bi bị đánh bay đi).
 *  - Thanh KÉO NHẸ: chỉnh xoáy bi trắng (trái = kéo, bi trắng lùi lại sau va chạm; phải = đẩy, bi trắng chạy theo).
 *  - Thanh LỰC: chạm / kéo để chọn lực rồi THẢ TAY là đánh. Kéo ra xa khỏi thanh rồi thả để huỷ.
 *  - Bi rơi vào lỗ không biến mất: nó vào dãy ô riêng bên dưới. Chạm ô để mở app, giữ ô để trả bi về bàn.
 *  - Giữ ngón tay lên một viên bi trên bàn để mở thẳng app đó.
 */
@Stable
class PoolGame(private val s: LauncherState) {
    val engine = PoolEngine()
    val aim = AimResult()

    /** Tăng mỗi khung hình để báo canvas vẽ lại. */
    var frame by mutableIntStateOf(0)
    var aimAngle by mutableFloatStateOf(-1.5707964f)
    var power by mutableFloatStateOf(0f)
    /** -1 = kéo mạnh, 0 = đánh giữa, +1 = đẩy mạnh. */
    var draw by mutableFloatStateOf(0f)
    var running by mutableStateOf(false)
    var aimHitKey by mutableStateOf<String?>(null)
    var rackTick by mutableIntStateOf(0)
    var cueSprite by mutableStateOf<ImageBitmap?>(null)

    /** Các ô riêng (khoá app), mới nhất ở đầu. */
    val tray = mutableStateListOf<String>()
    val sprites = mutableStateMapOf<String, ImageBitmap>()

    /** Vị trí góc trên-trái của bàn trong cửa sổ (px), dùng để tính hiệu ứng mở app. */
    var origin: Offset = Offset.Zero

    init {
        tray.addAll(s.store.potted.value.split('\n').filter { it.isNotBlank() })
    }

    private fun persist() {
        s.store.potted.value = tray.joinToString("\n")
    }

    private fun haptic(kind: Int) {
        try {
            s.act.window.decorView.performHapticFeedback(kind)
        } catch (_: Exception) {
        }
    }

    /** Xếp bàn lại theo danh sách app hiện có ([ordered]: dùng nhiều nhất đứng đầu). */
    fun relayout(w: Float, h: Float, ordered: List<String>) {
        val valid = ordered.toHashSet()
        val keep = tray.filter { it in valid }
        tray.clear()
        tray.addAll(keep)
        engine.layout(w, h, ordered, keep)
        power = 0f
        running = false
        persist()
        recomputeAim()
    }

    fun rerack() {
        tray.clear()
        persist()
        rackTick++
    }

    fun aimAt(wx: Float, wy: Float) {
        val c = engine.cue
        val dx = wx - c.x
        val dy = wy - c.y
        if (dx * dx + dy * dy < 6f) return
        aimAngle = atan2(dy, dx)
        recomputeAim()
    }

    fun recomputeAim() {
        if (engine.cue.potted || running) {
            aimHitKey = null
        } else {
            engine.predict(aimAngle, aim)
            aimHitKey = aim.hitBall?.key
        }
        frame++
    }

    fun fire() {
        val p = power
        power = 0f
        if (p < 0.05f || running || engine.cue.potted || engine.anyMoving()) return
        engine.shoot(aimAngle, p, draw)
        android.util.Log.d("MyLauncher", "pool: fire power=${"%.2f".format(p)} draw=${"%.2f".format(draw)} angle=${"%.2f".format(aimAngle)}")
        aimHitKey = null
        running = true
        haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        frame++
    }

    fun tick(dt: Float) {
        engine.advance(dt)
        if (engine.newlyPotted.isNotEmpty()) {
            for (b in engine.newlyPotted) {
                val k = b.key ?: continue
                tray.remove(k)
                tray.add(0, k)
            }
            android.util.Log.d("MyLauncher", "pool: potted ${engine.newlyPotted.mapNotNull { it.key }} tray=${tray.size}")
            engine.newlyPotted.clear()
            persist()
            haptic(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        val settled = !engine.anyMoving() && !engine.cueScratch && engine.balls.none { it.potted && it.sinkT < 1f }
        if (settled) {
            running = false
            recomputeAim()
        } else {
            frame++
        }
    }

    fun putBack(key: String) {
        val b = engine.ballByKey(key) ?: return
        engine.putBack(b)
        tray.remove(key)
        persist()
        haptic(HapticFeedbackConstants.LONG_PRESS)
        recomputeAim()
    }

    fun openFromTable(b: PoolBall, rPx: Float) {
        val k = b.key ?: return
        val app = s.byKey[k] ?: return
        val rail = 1.8f * rPx
        val cx = origin.x + rail + b.x * rPx
        val cy = origin.y + rail + b.y * rPx
        haptic(HapticFeedbackConstants.LONG_PRESS)
        s.launch(app, Rect(cx - rPx, cy - rPx, cx + rPx, cy + rPx))
    }
}

// ---------------------------------------------------------------------------------------------
// Màn hình
// ---------------------------------------------------------------------------------------------

@Composable
fun PoolHome(s: LauncherState) {
    val game = s.pool
    val dens = LocalDensity.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF10151B), Color(0xFF05070A))))
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val totalW = constraints.maxWidth.toFloat()
            val totalH = constraints.maxHeight.toFloat()
            val margin = 6f * dens.density
            val panelMin = 132f * dens.density
            var tw = totalW - 2f * margin
            var th = tw * 16f / 9f
            if (th > totalH - panelMin) {
                th = totalH - panelMin
                tw = th * 9f / 16f
            }
            val twDp = with(dens) { tw.toDp() }
            val thDp = with(dens) { th.toDp() }
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(4.dp))
                PoolTable(s, game, tw, th, Modifier.size(twDp, thDp))
                PoolPanel(s, game, Modifier.width(twDp).weight(1f))
            }
        }
    }
}

@Composable
private fun PoolTable(s: LauncherState, game: PoolGame, tw: Float, th: Float, modifier: Modifier) {
    val dens = LocalDensity.current
    val visible = remember(s.apps, s.store.hidden) { s.apps.filter { it.key !in s.store.hidden } }
    val sig = remember(visible) { visible.mapTo(HashSet()) { it.key }.hashCode() }
    val rPx = remember(visible.size, tw, th) {
        PoolEngine.fitRadius(tw, th, visible.size, 9f * dens.density, 22f * dens.density)
    }
    val rail = 1.8f * rPx
    val wU = (tw - 2f * rail) / rPx
    val hU = (th - 2f * rail) / rPx
    val spritePx = (2f * rPx).roundToInt().coerceIn(32, 192)

    // Xếp lại bàn khi tập ứng dụng / kích thước thay đổi (không xếp lại chỉ vì thứ tự dùng thay đổi).
    LaunchedEffect(sig, (wU * 50f).toInt(), (hU * 50f).toInt(), game.rackTick) {
        if (visible.isEmpty()) return@LaunchedEffect
        val counts = s.store.launchCounts
        val ordered = visible
            .sortedWith(compareByDescending<AppEntry> { counts[it.key] ?: 0 }.thenBy { it.label.lowercase() })
            .map { it.key }
        game.relayout(wU, hU, ordered)
    }

    // Vẽ sẵn sprite bi (icon app cắt tròn + bóng cầu) ở nền.
    LaunchedEffect(sig, spritePx, s.store.iconVersion, s.store.iconPack.value) {
        val apps = visible
        val built = withContext(Dispatchers.Default) {
            val m = HashMap<String, ImageBitmap>()
            for (a in apps) {
                try {
                    m[a.key] = ballSprite(s.icons.get(a).asAndroidBitmap(), spritePx)
                } catch (_: Exception) {
                    m[a.key] = ballSprite(null, spritePx)
                }
            }
            m
        }
        val cue = withContext(Dispatchers.Default) { ballSprite(null, spritePx, cue = true) }
        game.sprites.clear()
        game.sprites.putAll(built)
        game.cueSprite = cue
        game.frame++
    }

    // Vòng lặp vật lý: chỉ chạy khi có bi đang chuyển động.
    LaunchedEffect(game.running) {
        if (!game.running) return@LaunchedEffect
        var last = 0L
        while (game.running) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 1f / 60f else (now - last) / 1_000_000_000f
                last = now
                game.tick(dt)
            }
        }
    }

    Box(
        modifier
            .clipToBounds()
            .onGloballyPositioned { game.origin = it.positionInWindow() }
            .pointerInput(rPx) {
                detectTapGestures(
                    onTap = { o -> game.aimAt((o.x - rail) / rPx, (o.y - rail) / rPx) },
                    onLongPress = { o ->
                        val b = game.engine.ballAt((o.x - rail) / rPx, (o.y - rail) / rPx, 2.3f)
                        if (b != null) game.openFromTable(b, rPx)
                    }
                )
            }
            .pointerInput(rPx) {
                detectDragGestures(
                    onDragStart = { o -> game.aimAt((o.x - rail) / rPx, (o.y - rail) / rPx) },
                    onDrag = { change, _ ->
                        change.consume()
                        game.aimAt((change.position.x - rail) / rPx, (change.position.y - rail) / rPx)
                    }
                )
            }
    ) {
        TableSurface(rPx)
        BallsLayer(game, rPx)

        // Tên ứng dụng của viên bi đang được ngắm.
        val key = game.aimHitKey
        val label = if (key != null && !game.running) s.byKey[key]?.label else null
        if (key != null && label != null) {
            val boxW = 140.dp
            Box(
                Modifier
                    .offset {
                        game.frame
                        val b = game.engine.ballByKey(key)
                        val bx = if (b != null) rail + b.x * rPx else 0f
                        val by = if (b != null) rail + b.y * rPx else 0f
                        IntOffset(
                            (bx - boxW.toPx() / 2f).roundToInt(),
                            max(0f, by - rPx * 2f - 26.dp.toPx()).roundToInt()
                        )
                    }
                    .width(boxW),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/** Mặt bàn tĩnh: khung gỗ, băng, nỉ, 6 lỗ. Không đọc state nên chỉ vẽ một lần. */
@Composable
private fun TableSurface(rPx: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val rail = 1.8f * rPx
        val corner = rail * 0.8f
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF86532A), Color(0xFF5A3219), Color(0xFF3C2212))),
            cornerRadius = CornerRadius(corner),
            size = size
        )
        drawRoundRect(
            color = Color(0x40FFFFFF),
            topLeft = Offset(1f, 1f),
            size = Size(w - 2f, h - 2f),
            cornerRadius = CornerRadius(corner),
            style = Stroke(width = 1.5f)
        )
        // băng
        val cu = rail * 0.5f
        drawRoundRect(
            color = Color(0xFF0A4A2F),
            topLeft = Offset(cu, cu),
            size = Size(w - 2f * cu, h - 2f * cu),
            cornerRadius = CornerRadius(rail * 0.3f)
        )
        // nỉ
        val pw = w - 2f * rail
        val ph = h - 2f * rail
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF22A06A), Color(0xFF11724A), Color(0xFF0A5636)),
                center = Offset(w / 2f, h * 0.45f),
                radius = h * 0.7f
            ),
            topLeft = Offset(rail, rail),
            size = Size(pw, ph)
        )
        // đường và chấm đầu bàn
        val hy = rail + ph * PoolEngine.HEAD_SPOT
        drawLine(Color(0x26FFFFFF), Offset(rail, hy), Offset(rail + pw, hy), strokeWidth = 1.5f)
        drawCircle(Color(0x40FFFFFF), radius = rPx * 0.16f, center = Offset(rail + pw / 2f, hy))
        // chấm kim cương trên khung gỗ
        val dotR = rail * 0.07f
        val dot = Color(0xCCF3E3C3)
        for (k in 1..7) {
            if (k == 4) continue
            val yy = rail + ph * k / 8f
            drawCircle(dot, dotR, Offset(rail * 0.25f, yy))
            drawCircle(dot, dotR, Offset(w - rail * 0.25f, yy))
        }
        for (k in 1..3) {
            val xx = rail + pw * k / 4f
            drawCircle(dot, dotR, Offset(xx, rail * 0.25f))
            drawCircle(dot, dotR, Offset(xx, h - rail * 0.25f))
        }
        // 6 lỗ
        val px = floatArrayOf(rail, rail + pw, rail, rail + pw, rail, rail + pw)
        val py = floatArrayOf(rail, rail, rail + ph / 2f, rail + ph / 2f, rail + ph, rail + ph)
        for (i in 0 until 6) {
            val r = if (i < 2 || i > 3) rPx * 1.7f else rPx * 1.6f
            val c = Offset(px[i], py[i])
            drawCircle(Color(0xFFB8924F), radius = r * 1.06f, center = c)
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0xFF000000), Color(0xFF16100A)), center = c, radius = r),
                radius = r,
                center = c
            )
        }
    }
}

/** Lớp động: bi, đường ngắm, gậy. Đọc game.frame nên vẽ lại mỗi khung hình khi có chuyển động. */
@Composable
private fun BallsLayer(game: PoolGame, rPx: Float) {
    Canvas(Modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val tick = game.frame
        val eng = game.engine
        val rail = 1.8f * rPx
        val d = density

        // bóng đổ
        for (b in eng.balls) {
            if (b.potted && b.sinkT >= 1f) continue
            val t = if (b.potted) b.sinkT else 0f
            val sc = 1f - 0.7f * t
            val al = 1f - 0.8f * t
            var bx = rail + b.x * rPx
            var by = rail + b.y * rPx
            if (b.potted) {
                val p = b.pocket.coerceIn(0, 5)
                val e = t * t
                bx += (rail + eng.pocketX[p] * rPx - bx) * e
                by += (rail + eng.pocketY[p] * rPx - by) * e
            }
            drawCircle(
                Color.Black.copy(alpha = 0.32f * al),
                radius = rPx * sc,
                center = Offset(bx + rPx * 0.14f, by + rPx * 0.2f)
            )
        }

        // bi
        for (b in eng.balls) {
            if (b.potted && b.sinkT >= 1f) continue
            val t = if (b.potted) b.sinkT else 0f
            val sc = 1f - 0.7f * t
            val al = 1f - 0.8f * t
            var bx = rail + b.x * rPx
            var by = rail + b.y * rPx
            if (b.potted) {
                val p = b.pocket.coerceIn(0, 5)
                val e = t * t
                bx += (rail + eng.pocketX[p] * rPx - bx) * e
                by += (rail + eng.pocketY[p] * rPx - by) * e
            }
            val rr = rPx * sc
            val key = b.key
            val sp = if (key == null) game.cueSprite else game.sprites[key]
            if (sp != null) {
                translate(left = bx - rr, top = by - rr) {
                    scale(scale = (2f * rr) / sp.width, pivot = Offset.Zero) {
                        drawImage(sp, topLeft = Offset.Zero, alpha = al)
                    }
                }
            } else {
                drawCircle(
                    color = if (key == null) Color(0xFFF5F5F0) else Color(0xFF8FA2AB),
                    radius = rr,
                    center = Offset(bx, by),
                    alpha = al
                )
            }
        }

        // đường ngắm + gậy
        val cue = eng.cue
        if (!game.running && !cue.potted) {
            val cx = rail + cue.x * rPx
            val cy = rail + cue.y * rPx
            val dx = cos(game.aimAngle)
            val dy = sin(game.aimAngle)
            val a = game.aim
            val gx = rail + a.gx * rPx
            val gy = rail + a.gy * rPx
            drawLine(
                color = Color.White.copy(alpha = 0.85f),
                start = Offset(cx + dx * rPx * 1.15f, cy + dy * rPx * 1.15f),
                end = Offset(gx, gy),
                strokeWidth = 2.2f * d,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * d, 7f * d))
            )
            drawCircle(Color.White.copy(alpha = 0.9f), radius = rPx, center = Offset(gx, gy), style = Stroke(width = 1.6f * d))
            val hit = a.hitBall
            if (hit != null) {
                val hx = rail + hit.x * rPx
                val hy = rail + hit.y * rPx
                drawCircle(Color(0xFFFFD54F), radius = rPx * 1.12f, center = Offset(hx, hy), style = Stroke(width = 2f * d))
                drawLine(
                    color = Color(0xFFFFD54F),
                    start = Offset(hx, hy),
                    end = Offset(hx + a.tx * rPx * 6f, hy + a.ty * rPx * 6f),
                    strokeWidth = 2.5f * d,
                    cap = StrokeCap.Round
                )
                if (a.cx != 0f || a.cy != 0f) {
                    drawLine(
                        color = Color(0xFF81D4FA).copy(alpha = 0.85f),
                        start = Offset(gx, gy),
                        end = Offset(gx + a.cx * rPx * 3.5f, gy + a.cy * rPx * 3.5f),
                        strokeWidth = 2f * d,
                        cap = StrokeCap.Round
                    )
                }
            }

            // gậy bida: kéo lùi theo thanh lực
            val gap = rPx * 1.6f + game.power * 7f * rPx
            val tx = cx - dx * gap
            val ty = cy - dy * gap
            fun seg(from: Float, to: Float, color: Color, width: Float) {
                drawLine(
                    color = color,
                    start = Offset(tx - dx * from * rPx, ty - dy * from * rPx),
                    end = Offset(tx - dx * to * rPx, ty - dy * to * rPx),
                    strokeWidth = width * rPx
                )
            }
            seg(0f, 0.7f, Color(0xFF4FC3F7), 0.42f)
            seg(0.7f, 1.5f, Color(0xFFF5F5F5), 0.45f)
            seg(1.5f, 10f, Color(0xFFEBC98F), 0.5f)
            seg(10f, 17f, Color(0xFFD9A96A), 0.62f)
            seg(17f, 18.2f, Color(0xFF8B1E1E), 0.78f)
            seg(18.2f, 28f, Color(0xFF3A2212), 0.8f)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Dãy ô riêng + 2 thanh điều khiển
// ---------------------------------------------------------------------------------------------

@Composable
private fun PoolPanel(s: LauncherState, game: PoolGame, modifier: Modifier) {
    Row(
        modifier.padding(top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TrayRow(s, game, Modifier.weight(1f).fillMaxWidth())
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PowerBar(game, Modifier.weight(1.25f).fillMaxHeight())
                DrawBar(game, Modifier.weight(1f).fillMaxHeight())
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(
            Modifier.fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RoundBtn(
                Modifier.onGloballyPositioned { s.pillBounds = it.boundsInWindow() },
                onClick = { s.openSpotlight() }
            ) { Icon(Icons.Filled.Search, "Tìm kiếm", tint = Color.White, modifier = Modifier.size(18.dp)) }
            RoundBtn(Modifier, onClick = { game.rerack() }) {
                Icon(Icons.Filled.Refresh, "Xếp lại bàn", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            RoundBtn(Modifier, onClick = { s.showSettings = true }) {
                Icon(Icons.Filled.Settings, "Cài đặt", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun RoundBtn(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun TrayRow(s: LauncherState, game: PoolGame, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x26FFFFFF)),
        contentAlignment = Alignment.CenterStart
    ) {
        val apps = game.tray.mapNotNull { s.byKey[it] }
        if (apps.isEmpty()) {
            Text(
                "Đánh bi vào lỗ → app rơi vào ô này.\nChạm: mở · Giữ: trả về bàn",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxSize()
            ) {
                items(apps, key = { it.key }) { app -> TraySlot(s, game, app) }
            }
        }
    }
}

@Composable
private fun TraySlot(s: LauncherState, game: PoolGame, app: AppEntry) {
    val bmp by produceState<ImageBitmap?>(s.icons.peek(app), app.key, s.store.iconVersion) {
        value = withContext(Dispatchers.Default) { s.icons.get(app) }
    }
    var rect by remember { mutableStateOf(Rect.Zero) }
    val pop = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
    Column(
        Modifier
            .width(56.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .onGloballyPositioned { rect = it.boundsInWindow() }
            .pointerInput(app.key) {
                detectTapGestures(
                    onTap = { s.launch(app, rect) },
                    onLongPress = { game.putBack(app.key) }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.radialGradient(listOf(Color(0xFF262626), Color(0xFF000000)))),
            contentAlignment = Alignment.Center
        ) {
            val b = bmp
            if (b != null) {
                Image(
                    bitmap = b,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                )
            }
        }
        Text(
            app.label,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = Color.White.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Thanh LỰC: chạm / kéo ngang để chọn lực, thả tay là đánh. Kéo ra xa theo chiều dọc rồi thả để huỷ. */
@Composable
private fun PowerBar(game: PoolGame, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x33FFFFFF))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val slack = 90.dp.toPx()
                    game.power = (down.position.x / w).coerceIn(0f, 1f)
                    down.consume()
                    var cancelled = false
                    var moves = 0
                    var lastX = down.position.x
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        cancelled = ch.position.y < -slack || ch.position.y > h + slack
                        if (!ch.pressed) break
                        game.power = (ch.position.x / w).coerceIn(0f, 1f)
                        lastX = ch.position.x
                        moves++
                        ch.consume()
                    }
                    android.util.Log.d("MyLauncher", "pool: bar down=${down.position.x.roundToInt()} last=${lastX.roundToInt()} w=${w.roundToInt()} moves=$moves cancelled=$cancelled")
                    if (cancelled) game.power = 0f
                    if (!cancelled) game.fire()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val p = game.power
            if (p > 0f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF43A047), Color(0xFFFDD835), Color(0xFFE53935)),
                        startX = 0f,
                        endX = size.width
                    ),
                    size = Size(size.width * p, size.height)
                )
            }
        }
        val p = game.power
        Text(
            if (p > 0f) "LỰC ${(p * 100f).roundToInt()}%" else "LỰC · thả để đánh",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** Thanh KÉO NHẸ: chỉnh xoáy bi trắng. Trái = kéo (bi lùi sau va chạm), giữa = đánh thẳng, phải = đẩy (bi chạy theo). */
@Composable
private fun DrawBar(game: PoolGame, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x33FFFFFF))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    fun setFrom(x: Float) {
                        var v = (x / w).coerceIn(0f, 1f) * 2f - 1f
                        if (abs(v) < 0.08f) v = 0f
                        game.draw = v
                    }
                    setFrom(down.position.x)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        setFrom(ch.position.x)
                        ch.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val v = game.draw
        val pct = (abs(v) * 100f).roundToInt()
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                when {
                    v < -0.05f -> "KÉO $pct%"
                    v > 0.05f -> "ĐẨY $pct%"
                    else -> "KÉO NHẸ"
                },
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.height(4.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            ) {
                val d = game.draw
                val mid = size.width / 2f
                val rr = size.height * 0.42f
                val x = ((d + 1f) / 2f * size.width).coerceIn(rr, size.width - rr)
                val cy = size.height / 2f
                val col = if (d < 0f) Color(0xFF4FC3F7) else Color(0xFFFFB74D)
                drawLine(Color.White.copy(alpha = 0.3f), Offset(rr, cy), Offset(size.width - rr, cy), strokeWidth = 4f, cap = StrokeCap.Round)
                drawLine(col, Offset(mid, cy), Offset(x, cy), strokeWidth = 4f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.55f), Offset(mid, cy - rr), Offset(mid, cy + rr), strokeWidth = 2f)
                drawCircle(Color.White, radius = rr, center = Offset(x, cy))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sprite bi
// ---------------------------------------------------------------------------------------------

/** Vẽ một viên bi: icon app cắt tròn (hoặc bi trắng) + bóng hình cầu + điểm sáng. */
private fun ballSprite(icon: Bitmap?, size: Int, cue: Boolean = false): ImageBitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val r = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    c.save()
    val clip = android.graphics.Path()
    clip.addCircle(r, r, r - 0.5f, android.graphics.Path.Direction.CW)
    c.clipPath(clip)
    if (icon != null) {
        val pad = size * 0.05f
        c.drawBitmap(icon, null, RectF(-pad, -pad, size + pad, size + pad), p)
    } else {
        p.color = if (cue) 0xFFF4F4EE.toInt() else 0xFF90A4AE.toInt()
        c.drawCircle(r, r, r, p)
    }
    p.shader = RadialGradient(
        r * 0.72f, r * 0.62f, r * 1.45f,
        intArrayOf(0x00000000, 0x00000000, 0x40000000, 0xA0000000.toInt()),
        floatArrayOf(0f, 0.5f, 0.82f, 1f),
        Shader.TileMode.CLAMP
    )
    c.drawCircle(r, r, r, p)
    p.shader = RadialGradient(
        r * 0.62f, r * 0.42f, r * 0.42f,
        intArrayOf(0xB0FFFFFF.toInt(), 0x00FFFFFF),
        null,
        Shader.TileMode.CLAMP
    )
    c.drawCircle(r * 0.62f, r * 0.42f, r * 0.42f, p)
    p.shader = null
    c.restore()
    p.style = Paint.Style.STROKE
    p.strokeWidth = max(1f, size * 0.035f)
    p.color = 0x66000000
    c.drawCircle(r, r, r - p.strokeWidth / 2f, p)
    return bmp.asImageBitmap()
}

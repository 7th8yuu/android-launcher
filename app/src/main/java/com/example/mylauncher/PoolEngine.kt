package com.example.mylauncher

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Engine vật lý bida (thuần Kotlin, không phụ thuộc Android để dễ kiểm thử).
 *
 * Đơn vị: bán kính bi = 1, thời gian = giây. Bàn là hình chữ nhật [0,w] x [0,h]; tâm bi chỉ đi được trong
 * [1,w-1] x [1,h-1] (bi chạm băng khi tâm ở sát mép đó).
 *
 * Mô hình bi có xoay (sx, sy = tốc độ bề mặt do xoay quanh trục x, y):
 *  - u = (vx - sy, vy + sx) là vận tốc điểm tiếp xúc với nỉ. u != 0: bi đang TRƯỢT, ma sát trượt kéo u về 0
 *    (u giảm với gia tốc 3.5 * a_trượt: 1 phần cho vận tốc, 2.5 phần cho xoay). u == 0: bi LĂN, chỉ chịu lực cản lăn.
 *  - Nhờ vậy cú "kéo" (xoay ngược) làm bi trắng chạy lùi sau khi va, cú "đẩy" (xoay thuận) làm bi trắng chạy theo.
 *  - Va chạm bi-bi: xung lượng dọc đường nối tâm, hệ số đàn hồi ~0.96, xoay giữ nguyên rồi ma sát nỉ xử lý tiếp.
 *  - Va băng: đàn hồi giảm nhẹ theo tốc độ; trạng thái lăn được giữ nguyên sau khi bật lại.
 *  - 6 lỗ (4 góc + 2 giữa): tâm bi lọt vào vòng bắt của lỗ thì rơi xuống.
 */
class PoolBall(val id: Int, val key: String?) {
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var sx = 0f
    var sy = 0f
    var potted = false
    var pocket = -1
    /** 0..1: hoạt ảnh rơi xuống lỗ (1 = xong). */
    var sinkT = 1f
    val isCue: Boolean get() = key == null
    fun moving(): Boolean = vx != 0f || vy != 0f || sx != 0f || sy != 0f
}

class AimResult {
    /** Vị trí tâm bi trắng khi chạm vật đầu tiên (hoặc băng). */
    var gx = 0f
    var gy = 0f
    var hitBall: PoolBall? = null
    /** Hướng bay của bi bị đánh (đơn vị). */
    var tx = 0f
    var ty = 0f
    /** Hướng bi trắng lệch đi sau va chạm (đơn vị, bi trắng đánh trơn không xoáy). */
    var cx = 0f
    var cy = 0f
    var dist = 0f
}

class PoolEngine {
    var w = 20f
        private set
    var h = 36f
        private set

    val balls = ArrayList<PoolBall>()
    var cue = PoolBall(0, null)
        private set

    val pocketX = FloatArray(6)
    val pocketY = FloatArray(6)
    val pocketR = FloatArray(6)

    /** Các bi vừa rơi xuống lỗ, UI lấy ra rồi xoá. */
    val newlyPotted = ArrayList<PoolBall>()
    var cueScratch = false
        private set

    // ---- Thông số vật lý (đơn vị: bán kính bi / giây) ----
    var maxSpeed = 105f
    var rollDecel = 15f
    var slideDecel = 130f
    var ballRestitution = 0.96f
    var cushionRestitution = 0.86f
    var cushionSpeedLoss = 0.0012f

    private var acc = 0f

    // ------------------------------------------------------------------
    // Bố trí bàn
    // ------------------------------------------------------------------

    /**
     * Xếp lại bàn. [keys]: khoá các ứng dụng, phần tử đầu = dùng nhiều nhất (được đặt ở hàng sát bi trắng).
     * [pottedKeys]: những ứng dụng đang nằm ở ô riêng (không có trên bàn).
     */
    fun layout(w: Float, h: Float, keys: List<String>, pottedKeys: Collection<String>) {
        this.w = w
        this.h = h
        balls.clear()
        newlyPotted.clear()
        cueScratch = false
        acc = 0f
        val rim = 0f
        val cr = 2.25f
        val sr = 2.05f
        pocketX[0] = rim; pocketY[0] = rim; pocketR[0] = cr
        pocketX[1] = w - rim; pocketY[1] = rim; pocketR[1] = cr
        pocketX[2] = rim; pocketY[2] = h * 0.5f; pocketR[2] = sr
        pocketX[3] = w - rim; pocketY[3] = h * 0.5f; pocketR[3] = sr
        pocketX[4] = rim; pocketY[4] = h - rim; pocketR[4] = cr
        pocketX[5] = w - rim; pocketY[5] = h - rim; pocketR[5] = cr

        cue = PoolBall(0, null)
        cue.x = w * 0.5f
        cue.y = h * HEAD_SPOT
        balls.add(cue)

        val pottedSet = pottedKeys.toHashSet()
        val onTable = keys.filter { it !in pottedSet }
        val gap = spacingFor(onTable.size, w, h)
        val pos = rackPositions(onTable.size, w, gap)
        var id = 1
        for (i in onTable.indices) {
            val b = PoolBall(id++, onTable[i])
            val p = pos[onTable.size - 1 - i]
            b.x = p.first
            b.y = p.second
            balls.add(b)
        }
        for (k in keys) {
            if (k in pottedSet) {
                val b = PoolBall(id++, k)
                b.potted = true
                b.sinkT = 1f
                balls.add(b)
            }
        }
    }

    fun ballByKey(key: String): PoolBall? = balls.firstOrNull { it.key == key }

    /** Đưa bi từ ô riêng trở lại bàn (đặt ở chỗ trống gần giữa bàn). */
    fun putBack(b: PoolBall) {
        if (!b.potted) return
        val spot = findFreeSpot(w * 0.5f, h * 0.52f)
        b.x = spot.first
        b.y = spot.second
        b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f
        b.potted = false
        b.pocket = -1
        b.sinkT = 1f
    }

    fun anyMoving(): Boolean {
        for (b in balls) if (!b.potted && b.moving()) return true
        return false
    }

    fun ballAt(x: Float, y: Float, maxDist: Float): PoolBall? {
        var best: PoolBall? = null
        var bd = maxDist * maxDist
        for (b in balls) {
            if (b.potted || b.isCue) continue
            val dx = b.x - x
            val dy = b.y - y
            val d = dx * dx + dy * dy
            if (d <= bd) { bd = d; best = b }
        }
        return best
    }

    // ------------------------------------------------------------------
    // Đánh bi
    // ------------------------------------------------------------------

    /**
     * @param angle hướng đánh (radian, hệ toạ độ bàn: x sang phải, y xuống dưới)
     * @param power 0..1
     * @param draw -1..1: -1 = kéo mạnh (xoáy ngược, bi trắng chạy lùi), 0 = đánh giữa, +1 = đẩy mạnh (xoáy thuận, bi trắng chạy theo)
     */
    fun shoot(angle: Float, power: Float, draw: Float) {
        if (cue.potted || anyMoving()) return
        val p = power.coerceIn(0f, 1f)
        val speed = maxSpeed * p.pow(1.3f)
        val dx = cos(angle)
        val dy = sin(angle)
        cue.vx = dx * speed
        cue.vy = dy * speed
        // Đánh ở độ cao b = 0.5 * draw bán kính: omega*R = 2.5 * b * v (chiều lăn thuận khi b > 0)
        // Xoáy tính theo tốc độ tham chiếu (có đáy nhỏ) để đánh nhẹ mà kéo/đẩy vẫn thấy tác dụng.
        val ref = max(speed, 0.25f * maxSpeed * min(1f, p * 6f))
        val k = 1.25f * draw.coerceIn(-1f, 1f)
        cue.sx = -k * dy * ref
        cue.sy = k * dx * ref
    }

    /** Dự đoán điểm chạm đầu tiên của bi trắng theo hướng [angle]. */
    fun predict(angle: Float, out: AimResult): AimResult {
        val dx = cos(angle)
        val dy = sin(angle)
        val cx = cue.x
        val cy = cue.y
        var tBest = Float.MAX_VALUE
        var hit: PoolBall? = null
        for (b in balls) {
            if (b.potted || b === cue) continue
            val px = b.x - cx
            val py = b.y - cy
            val proj = px * dx + py * dy
            if (proj <= 0f) continue
            val perp2 = px * px + py * py - proj * proj
            if (perp2 >= 4f) continue
            val t = proj - sqrt(4f - perp2)
            if (t < 0f) continue
            if (t < tBest) { tBest = t; hit = b }
        }
        var tWall = Float.MAX_VALUE
        if (dx > 1e-6f) tWall = min(tWall, (w - 1f - cx) / dx)
        if (dx < -1e-6f) tWall = min(tWall, (1f - cx) / dx)
        if (dy > 1e-6f) tWall = min(tWall, (h - 1f - cy) / dy)
        if (dy < -1e-6f) tWall = min(tWall, (1f - cy) / dy)
        tWall = max(tWall, 0f)
        out.hitBall = null
        if (hit != null && tBest < tWall) {
            out.hitBall = hit
            out.dist = tBest
            out.gx = cx + dx * tBest
            out.gy = cy + dy * tBest
            var nx = hit.x - out.gx
            var ny = hit.y - out.gy
            val l = sqrt(nx * nx + ny * ny)
            if (l > 1e-6f) { nx /= l; ny /= l }
            out.tx = nx
            out.ty = ny
            var qx = dx - (dx * nx + dy * ny) * nx
            var qy = dy - (dx * nx + dy * ny) * ny
            val ql = sqrt(qx * qx + qy * qy)
            if (ql > 1e-4f) { qx /= ql; qy /= ql } else { qx = 0f; qy = 0f }
            out.cx = qx
            out.cy = qy
        } else {
            out.dist = tWall
            out.gx = cx + dx * tWall
            out.gy = cy + dy * tWall
            out.tx = 0f; out.ty = 0f; out.cx = 0f; out.cy = 0f
        }
        return out
    }

    // ------------------------------------------------------------------
    // Mô phỏng
    // ------------------------------------------------------------------

    /** Chạy [dt] giây (chia thành các bước nhỏ cố định). */
    fun advance(dt: Float) {
        acc += min(dt, 0.05f)
        var steps = 0
        while (acc >= STEP && steps < 12) {
            step(STEP)
            acc -= STEP
            steps++
        }
        if (steps >= 12) acc = 0f
        for (b in balls) {
            if (b.potted && b.sinkT < 1f) b.sinkT = min(1f, b.sinkT + dt / SINK_TIME)
        }
        if (cueScratch && cue.sinkT >= 1f && !anyMoving()) respawnCue()
    }

    fun step(dt: Float) {
        val n = balls.size
        for (i in 0 until n) {
            val b = balls[i]
            if (!b.potted) integrate(b, dt)
        }
        checkPockets()
        for (iter in 0 until 2) collide()
        for (i in 0 until n) {
            val b = balls[i]
            if (!b.potted) cushions(b)
        }
    }

    private fun integrate(b: PoolBall, dt: Float) {
        if (!b.moving()) return
        val ux = b.vx - b.sy
        val uy = b.vy + b.sx
        val us = sqrt(ux * ux + uy * uy)
        var t = dt
        if (us > 1e-3f) {
            val ts = min(dt, us / (3.5f * slideDecel))
            val ix = ux / us
            val iy = uy / us
            b.vx -= slideDecel * ix * ts
            b.vy -= slideDecel * iy * ts
            b.sy += 2.5f * slideDecel * ix * ts
            b.sx -= 2.5f * slideDecel * iy * ts
            if (ts < dt) {
                b.sy = b.vx
                b.sx = -b.vy
                t = dt - ts
            } else {
                t = 0f
            }
        }
        if (t > 0f) {
            val sp = sqrt(b.vx * b.vx + b.vy * b.vy)
            val dec = rollDecel * t
            if (sp <= dec || sp < 0.05f) {
                b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f
            } else {
                val f = (sp - dec) / sp
                b.vx *= f
                b.vy *= f
                b.sy = b.vx
                b.sx = -b.vy
            }
        } else if (abs(b.vx) < 0.02f && abs(b.vy) < 0.02f && abs(b.sx) < 0.02f && abs(b.sy) < 0.02f) {
            b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f
        }
        b.x += b.vx * dt
        b.y += b.vy * dt
    }

    private fun checkPockets() {
        for (b in balls) {
            if (b.potted) continue
            for (p in 0 until 6) {
                val dx = b.x - pocketX[p]
                val dy = b.y - pocketY[p]
                val r = pocketR[p]
                if (dx * dx + dy * dy < r * r) {
                    b.potted = true
                    b.pocket = p
                    b.sinkT = 0f
                    b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f
                    if (b.isCue) cueScratch = true else newlyPotted.add(b)
                    break
                }
            }
        }
    }

    private fun collide() {
        val n = balls.size
        for (i in 0 until n) {
            val a = balls[i]
            if (a.potted) continue
            val am = a.moving()
            for (j in i + 1 until n) {
                val b = balls[j]
                if (b.potted) continue
                if (!am && !b.moving()) continue
                val dx = a.x - b.x
                if (dx >= 2f || dx <= -2f) continue
                val dy = a.y - b.y
                if (dy >= 2f || dy <= -2f) continue
                val d2 = dx * dx + dy * dy
                if (d2 >= 4f) continue
                var nx: Float
                var ny: Float
                val d: Float
                if (d2 < 1e-10f) {
                    nx = 1f; ny = 0f; d = 0f
                } else {
                    d = sqrt(d2)
                    nx = dx / d
                    ny = dy / d
                }
                val rel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
                if (rel < 0f) {
                    val j2 = -(1f + ballRestitution) * 0.5f * rel
                    a.vx += j2 * nx
                    a.vy += j2 * ny
                    b.vx -= j2 * nx
                    b.vy -= j2 * ny
                }
                val pen = (2f - d) * 0.5f + 0.0002f
                a.x += nx * pen
                a.y += ny * pen
                b.x -= nx * pen
                b.y -= ny * pen
            }
        }
    }

    private fun restitution(vn: Float): Float = max(0.55f, cushionRestitution - cushionSpeedLoss * abs(vn))

    private fun cushions(b: PoolBall) {
        val maxX = w - 1f
        val maxY = h - 1f
        if (b.x < 1f) {
            b.x = 1f
            if (b.vx < 0f) { val e = restitution(b.vx); b.vx *= -e; b.sy *= -e }
        } else if (b.x > maxX) {
            b.x = maxX
            if (b.vx > 0f) { val e = restitution(b.vx); b.vx *= -e; b.sy *= -e }
        }
        if (b.y < 1f) {
            b.y = 1f
            if (b.vy < 0f) { val e = restitution(b.vy); b.vy *= -e; b.sx *= -e }
        } else if (b.y > maxY) {
            b.y = maxY
            if (b.vy > 0f) { val e = restitution(b.vy); b.vy *= -e; b.sx *= -e }
        }
    }

    // ------------------------------------------------------------------
    // Tiện ích
    // ------------------------------------------------------------------

    private fun respawnCue() {
        val spot = findFreeSpot(w * 0.5f, h * HEAD_SPOT)
        cue.x = spot.first
        cue.y = spot.second
        cue.vx = 0f; cue.vy = 0f; cue.sx = 0f; cue.sy = 0f
        cue.potted = false
        cue.pocket = -1
        cue.sinkT = 1f
        cueScratch = false
    }

    private fun isFree(x: Float, y: Float): Boolean {
        if (x < 1.5f || y < 1.5f || x > w - 1.5f || y > h - 1.5f) return false
        for (p in 0 until 6) {
            val dx = x - pocketX[p]
            val dy = y - pocketY[p]
            val r = pocketR[p] + 1.2f
            if (dx * dx + dy * dy < r * r) return false
        }
        for (b in balls) {
            if (b.potted) continue
            val dx = x - b.x
            val dy = y - b.y
            if (dx * dx + dy * dy < 4.4f * 1.0f) return false
        }
        return true
    }

    private fun findFreeSpot(cx: Float, cy: Float): Pair<Float, Float> {
        if (isFree(cx, cy)) return Pair(cx, cy)
        var ring = 1
        while (ring < 60) {
            val rr = ring * 1.1f
            val count = max(8, (rr * 6.2831855f / 1.1f).toInt())
            for (k in 0 until count) {
                val a = 6.2831855f * k / count
                val x = cx + rr * cos(a)
                val y = cy + rr * sin(a)
                if (isFree(x, y)) return Pair(x, y)
            }
            ring++
        }
        return Pair(cx, cy)
    }

    companion object {
        const val STEP = 1f / 240f
        const val SINK_TIME = 0.22f
        const val HEAD_SPOT = 0.82f
        /** Phần trên của sân dành cho khối bi (tỉ lệ theo chiều cao). */
        const val RACK_REGION = 0.60f
        const val MIN_GAP = 2.06f
        const val MAX_GAP = 3.4f
        /** Khoảng cách giữa các tâm bi dùng khi chọn cỡ bi (để các bi không dính chặt vào nhau). */
        const val FIT_GAP = 2.5f
        private const val RACK_TOP = 2.9f

        private fun columnsFor(w: Float, gap: Float): Int {
            val usable = w - 3.2f
            return max(1, floor((usable - 2f - gap * 0.5f) / gap).toInt() + 1)
        }

        /** Vị trí các bi trong khối xếp lục giác (từ trên xuống dưới), khoảng cách tâm = [gap]. */
        fun rackPositions(n: Int, w: Float, gap: Float): List<Pair<Float, Float>> {
            val out = ArrayList<Pair<Float, Float>>(n)
            if (n <= 0) return out
            val row = gap * 0.8660254f
            val cols = columnsFor(w, gap)
            val rows = (n + cols - 1) / cols
            val fullW = (cols - 1) * gap + 2f + (if (rows > 1) gap * 0.5f else 0f)
            val x0 = (w - fullW) * 0.5f + 1f
            var placed = 0
            for (r in 0 until rows) {
                val inRow = min(cols, n - placed)
                val offset = if (r % 2 == 1) gap * 0.5f else 0f
                val shift = (cols - inRow) * gap * 0.5f
                for (c in 0 until inRow) {
                    out.add(Pair(x0 + offset + shift + c * gap, RACK_TOP + r * row))
                }
                placed += inRow
            }
            return out
        }

        /** Toạ độ y đáy khối xếp (tâm hàng cuối + bán kính). */
        fun rackBottom(n: Int, w: Float, gap: Float): Float {
            if (n <= 0) return 0f
            val cols = columnsFor(w, gap)
            val rows = (n + cols - 1) / cols
            return RACK_TOP + (rows - 1) * gap * 0.8660254f + 1f
        }

        /** Khoảng cách xếp lớn nhất (tối đa [MAX_GAP]) mà khối bi vẫn nằm gọn trong phần trên của sân. */
        fun spacingFor(n: Int, w: Float, h: Float): Float {
            var g = MAX_GAP
            while (g > MIN_GAP) {
                if (rackBottom(n, w, g) <= h * RACK_REGION) return g
                g -= 0.04f
            }
            return MIN_GAP
        }

        /**
         * Chọn bán kính bi lớn nhất (cùng đơn vị với bàn) sao cho khối bi nằm gọn ở phần trên của sân,
         * chừa chỗ phía dưới để đánh. Viền bàn dày [railK] * bán kính mỗi bên.
         */
        fun fitRadius(tableW: Float, tableH: Float, n: Int, rMin: Float, rMax: Float, railK: Float = 1.8f): Float {
            var r = rMax
            while (r > rMin) {
                val wU = (tableW - 2f * railK * r) / r
                val hU = (tableH - 2f * railK * r) / r
                if (n <= 0 || rackBottom(n, wU, FIT_GAP) <= hU * RACK_REGION) return r
                r -= 0.25f
            }
            return rMin
        }
    }
}

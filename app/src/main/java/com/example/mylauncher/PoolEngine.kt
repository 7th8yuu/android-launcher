package com.example.mylauncher

import kotlin.math.abs
import kotlin.math.cos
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
 *    Nếu bi có xoáy ngang (sz) thì có thêm ma sát tiếp tuyến nhỏ giữa hai bi (bi bị đánh bị "ném" lệch đi chút ít).
 *  - Va băng: đàn hồi giảm nhẹ theo tốc độ; trạng thái lăn được giữ nguyên sau khi bật lại.
 *    Xoáy ngang (sz, "effet") ma sát với băng nên làm bi lệch dọc theo băng: đánh bên phải thì rẽ phải sau khi chạm băng.
 *  - 6 lỗ (4 góc + 2 giữa): tâm bi lọt vào vòng bắt của lỗ thì rơi xuống.
 *  - Các bi xếp thành khối TAM GIÁC, đỉnh quay về phía bi trắng; app dùng nhiều nhất nằm ở đỉnh.
 */
class PoolBall(val id: Int, val key: String?) {
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var sx = 0f
    var sy = 0f
    /** Xoáy ngang (quanh trục thẳng đứng) dạng tốc độ bề mặt. > 0 = ngược chiều kim đồng hồ trên màn hình = đánh bên PHẢI. */
    var sz = 0f
    /** Khối lượng tương đối (bi app = 1). Bi trắng nặng hơn một chút để cú phá khối bi lớn vẫn bung ra được. */
    var mass = 1f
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
    /** Hướng bi trắng đi tiếp sau va chạm (đơn vị, bi trắng đánh trơn không xoáy). */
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
    /** Khối lượng bi trắng khi đánh hết lực (cú phá); lực thấp hơn thì bi trắng nặng bằng bi app. */
    var cueMass = 2.5f
    var maxSpeed = 105f
    var breakBoost = 160f
    /** Độ mạnh xoáy kéo/đẩy khi đánh lệch tối đa (tỉ lệ với tốc độ bi). */
    var spinGain = 1.25f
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
     * Xếp lại bàn. [keys]: khoá các ứng dụng, phần tử đầu = dùng nhiều nhất (đứng ở ĐỈNH tam giác, sát bi trắng).
     * [pottedKeys]: những ứng dụng đang nằm ở ô riêng (không có trên bàn).
     * [cornerCap] / [sideCap]: bán kính vòng bắt của lỗ góc / lỗ giữa (đơn vị bán kính bi).
     */
    fun layout(
        w: Float, h: Float, keys: List<String>, pottedKeys: Collection<String>,
        cornerCap: Float = 2.25f, sideCap: Float = 2.05f
    ) {
        this.w = w
        this.h = h
        balls.clear()
        newlyPotted.clear()
        cueScratch = false
        acc = 0f
        val rim = 0f
        val cr = cornerCap
        val sr = sideCap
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
        val pos = rackPositions(onTable.size, w, h)
        var id = 1
        for (i in onTable.indices) {
            val b = PoolBall(id++, onTable[i])
            val p = pos[i]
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
        b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f; b.sz = 0f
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
     * @param side -1..1: -1 = đánh bên trái tâm bi, 0 = giữa, +1 = đánh bên phải (xoáy ngang / effet)
     */
    fun shoot(angle: Float, power: Float, draw: Float, side: Float = 0f) {
        if (cue.potted || anyMoving()) return
        val p = power.coerceIn(0f, 1f)
        val speed = speedFor(p)
        cue.mass = 1f + (cueMass - 1f) * breakZone(p)
        val dx = cos(angle)
        val dy = sin(angle)
        cue.vx = dx * speed
        cue.vy = dy * speed
        // Đánh ở độ cao b = 0.5 * draw bán kính: omega*R = 2.5 * b * v (chiều lăn thuận khi b > 0)
        // Xoáy tính theo tốc độ tham chiếu (có đáy nhỏ) để đánh nhẹ mà kéo/đẩy vẫn thấy tác dụng.
        val ref = max(speed, 0.25f * maxSpeed * min(1f, p * 6f))
        val k = spinGain * draw.coerceIn(-1f, 1f)
        cue.sx = -k * dy * ref
        cue.sy = k * dx * ref
        cue.sz = side.coerceIn(-1f, 1f) * ref * (spinGain / 1.25f)
    }

    /** 0 khi lực <= 0.7, tăng mượt lên 1 ở lực tối đa: "vùng phá" ở cuối thanh lực. */
    fun breakZone(p: Float): Float {
        val t = ((p - 0.7f) / 0.3f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Tốc độ bi trắng theo lực 0..1. Tới 70% lực là đường cong êm, bi trắng nặng như mọi bi (kéo / đẩy / dừng đúng như thật).
     * 30% cuối (vùng đỏ) là cú PHÁ: cộng thêm [breakBoost] và bi trắng nặng dần lên [cueMass] để khối nhiều bi bung ra.
     */
    fun speedFor(p: Float): Float = maxSpeed * p.pow(1.3f) + breakBoost * breakZone(p)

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
            // Bi trắng đánh thường nặng bằng bi app: v' = d - (1+e)/2·(d·n)·n (gần như đi theo tiếp tuyến)
            val dn = dx * nx + dy * ny
            val k = (1f + ballRestitution) * 0.5f   // bi trắng bình thường nặng bằng bi app (cú phá nặng hơn, bỏ qua)
            var qx = dx - k * dn * nx
            var qy = dy - k * dn * ny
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
        if (!b.moving()) {
            b.sz = 0f
            return
        }
        if (b.sz != 0f) {
            b.sz *= 1f - SZ_DECAY * dt
            if (abs(b.sz) < 0.05f) b.sz = 0f
        }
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
                b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f; b.sz = 0f
            } else {
                val f = (sp - dec) / sp
                b.vx *= f
                b.vy *= f
                b.sy = b.vx
                b.sx = -b.vy
            }
        } else if (abs(b.vx) < 0.02f && abs(b.vy) < 0.02f && abs(b.sx) < 0.02f && abs(b.sy) < 0.02f) {
            b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f; b.sz = 0f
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
                    b.vx = 0f; b.vy = 0f; b.sx = 0f; b.sy = 0f; b.sz = 0f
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
                val ima = 1f / a.mass
                val imb = 1f / b.mass
                val rel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
                if (rel < 0f) {
                    val jn = -(1f + ballRestitution) * rel / (ima + imb)
                    a.vx += jn * ima * nx
                    a.vy += jn * ima * ny
                    b.vx -= jn * imb * nx
                    b.vy -= jn * imb * ny
                    if (a.sz != 0f || b.sz != 0f) {
                        // Ma sát tiếp tuyến giữa hai bi (do xoáy ngang): t = (-ny, nx), u = vận tốc trượt tại điểm chạm.
                        val tx = -ny
                        val ty = nx
                        val u = (a.vx - b.vx) * tx + (a.vy - b.vy) * ty + a.sz + b.sz
                        val au = abs(u)
                        if (au > 1e-4f) {
                            val jt = min(BALL_MU * jn, au / (3.5f * (ima + imb)))
                            val s = if (u > 0f) 1f else -1f
                            a.vx -= jt * s * tx * ima
                            a.vy -= jt * s * ty * ima
                            b.vx += jt * s * tx * imb
                            b.vy += jt * s * ty * imb
                            a.sz -= 2.5f * jt * s * ima
                            b.sz -= 2.5f * jt * s * imb
                        }
                    }
                }
                // Tách hai bi chồng nhau: bi nhẹ bị đẩy nhiều hơn.
                val pen = (2f - d) + 0.0004f
                val wa = imb / (ima + imb)
                a.x += nx * pen * wa
                a.y += ny * pen * wa
                b.x -= nx * pen * (1f - wa)
                b.y -= ny * pen * (1f - wa)
            }
        }
    }

    private fun restitution(vn: Float): Float = max(0.55f, cushionRestitution - cushionSpeedLoss * abs(vn))

    private fun cushions(b: PoolBall) {
        val maxX = w - 1f
        val maxY = h - 1f
        if (b.x < 1f) {
            b.x = 1f
            if (b.vx < 0f) { val vn = -b.vx; val e = restitution(b.vx); b.vx *= -e; b.sy *= -e; wallEnglish(b, vn, e, WALL_LEFT) }
        } else if (b.x > maxX) {
            b.x = maxX
            if (b.vx > 0f) { val vn = b.vx; val e = restitution(b.vx); b.vx *= -e; b.sy *= -e; wallEnglish(b, vn, e, WALL_RIGHT) }
        }
        if (b.y < 1f) {
            b.y = 1f
            if (b.vy < 0f) { val vn = -b.vy; val e = restitution(b.vy); b.vy *= -e; b.sx *= -e; wallEnglish(b, vn, e, WALL_TOP) }
        } else if (b.y > maxY) {
            b.y = maxY
            if (b.vy > 0f) { val vn = b.vy; val e = restitution(b.vy); b.vy *= -e; b.sx *= -e; wallEnglish(b, vn, e, WALL_BOTTOM) }
        }
    }

    /**
     * Ma sát giữa xoáy ngang và băng. Điểm bi chạm băng có vận tốc trượt u = vt -/+ sz (vt = vận tốc dọc băng):
     * băng phải & băng trên: u = vt - sz; băng trái & băng dưới: u = vt + sz. Ma sát (hệ số [WALL_MU]) kéo u về 0,
     * làm bi lệch dọc băng và làm giảm xoáy. Bi không có xoáy ngang thì không bị ảnh hưởng.
     */
    private fun wallEnglish(b: PoolBall, vn: Float, e: Float, wall: Int) {
        if (b.sz == 0f) return
        val sgn = if (wall == WALL_RIGHT || wall == WALL_TOP) 1f else -1f
        val vt = if (wall == WALL_LEFT || wall == WALL_RIGHT) b.vy else b.vx
        val u = vt - sgn * b.sz
        val au = abs(u)
        if (au < 1e-4f) return
        val jt = min(WALL_MU * (1f + e) * vn, au / 3.5f)
        val s = if (u > 0f) 1f else -1f
        if (wall == WALL_LEFT || wall == WALL_RIGHT) b.vy -= jt * s else b.vx -= jt * s
        b.sz += sgn * 2.5f * jt * s
    }

    // ------------------------------------------------------------------
    // Tiện ích
    // ------------------------------------------------------------------

    private fun respawnCue() {
        val spot = findFreeSpot(w * 0.5f, h * HEAD_SPOT)
        cue.x = spot.first
        cue.y = spot.second
        cue.vx = 0f; cue.vy = 0f; cue.sx = 0f; cue.sy = 0f; cue.sz = 0f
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

        /** Khoảng cách tâm giữa hai bi cạnh nhau trong khối tam giác (2.0 = chạm nhau). */
        const val TRI_GAP = 2.06f
        private const val ROW = 0.8660254f

        /** Ma sát bi-băng (xoáy ngang), bi-bi, và tốc độ tắt dần của xoáy ngang trên nỉ (1/giây). */
        const val WALL_MU = 0.2f
        const val BALL_MU = 0.06f
        const val SZ_DECAY = 0.9f

        private const val WALL_LEFT = 0
        private const val WALL_RIGHT = 1
        private const val WALL_TOP = 2
        private const val WALL_BOTTOM = 3

        /** Số hàng của khối tam giác chứa [n] bi (hàng k có k bi). */
        fun triRows(n: Int): Int {
            if (n <= 0) return 0
            var k = 1
            while (k * (k + 1) / 2 < n) k++
            return k
        }

        /** Chiều rộng khối tam giác (tính cả bán kính hai bi ngoài cùng). */
        fun rackWidth(n: Int, gap: Float = TRI_GAP): Float =
            if (n <= 0) 0f else (triRows(n) - 1) * gap + 2f

        /** Khoảng cách theo trục y giữa tâm bi đỉnh và tâm hàng đáy. */
        fun rackSpan(n: Int, gap: Float = TRI_GAP): Float =
            if (n <= 0) 0f else (triRows(n) - 1) * gap * ROW

        /** Toạ độ y của bi ở ĐỈNH tam giác (đỉnh là phần thấp nhất, gần bi trắng nhất). */
        fun apexY(n: Int, h: Float, gap: Float = TRI_GAP): Float =
            min(0.5f * h, max(0.30f * h, rackSpan(n, gap) + 3.6f))

        /**
         * Vị trí các bi trong khối tam giác, phần tử 0 = bi đỉnh, rồi lần lượt từng hàng 2, 3, 4... bi.
         * Hàng đáy thiếu bi thì được căn giữa nhưng vẫn nằm đúng ô lưới (không chồng lên hàng trên).
         */
        fun rackPositions(n: Int, w: Float, h: Float, gap: Float = TRI_GAP): List<Pair<Float, Float>> {
            val out = ArrayList<Pair<Float, Float>>(maxOf(n, 0))
            if (n <= 0) return out
            val k = triRows(n)
            val rowH = gap * ROW
            val ay = apexY(n, h, gap)
            val cx = w * 0.5f
            var placed = 0
            for (r in 0 until k) {
                val inRow = min(r + 1, n - placed)
                val j0 = if (inRow < r + 1) (r + 1 - inRow) / 2 else 0
                val y = ay - r * rowH
                for (c in 0 until inRow) {
                    out.add(Pair(cx + (j0 + c - r * 0.5f) * gap, y))
                }
                placed += inRow
            }
            return out
        }

        /** Trần bán kính bi theo số app: tới 16 app giữ cỡ lớn nhất, nhiều hơn thì nhỏ dần (~15dp với 27 app, ~7dp với 90-100 app). */
        fun radiusCap(n: Int, rMax: Float): Float =
            if (n <= 16) rMax else rMax * (16f / n).pow(0.65f)

        /** Độ dày viền bàn (px) không tăng/giảm theo cỡ bi quá nhiều để bàn vẫn đủ rộng khi bi rất nhỏ. */
        fun railFor(r: Float, railMin: Float, railMax: Float): Float = (1.8f * r).coerceIn(railMin, railMax)

        /** Bán kính vòng bắt của lỗ góc / lỗ giữa (đơn vị bán kính bi), có mức tối thiểu theo px để lỗ vẫn dễ trúng khi bi nhỏ. */
        fun cornerCapFor(r: Float, minPx: Float): Float = max(2.2f, minPx / r)
        fun sideCapFor(r: Float, minPx: Float): Float = max(2.0f, minPx * 0.9f / r)

        /**
         * Chọn bán kính bi (px) lớn nhất không vượt [radiusCap] sao cho khối tam giác nằm gọn: vừa bề ngang
         * (chừa chỗ cho lỗ góc) và chỉ chiếm phần trên của sân, chừa chỗ phía dưới để đánh.
         */
        fun fitRadius(
            tableW: Float, tableH: Float, n: Int,
            rMin: Float, rMax: Float,
            railMin: Float, railMax: Float, cornerMinPx: Float
        ): Float {
            var r = max(rMin, min(rMax, radiusCap(n, rMax)))
            if (n <= 0) return r
            val rackW = rackWidth(n)
            val span = rackSpan(n)
            while (r > rMin) {
                val rail = railFor(r, railMin, railMax)
                val wU = (tableW - 2f * rail) / r
                val hU = (tableH - 2f * rail) / r
                val capC = cornerCapFor(r, cornerMinPx)
                if (rackW + 2f * (capC + 0.6f) <= wU && span + 3.6f <= 0.46f * hU) return r
                r -= 0.25f
            }
            return rMin
        }
    }
}

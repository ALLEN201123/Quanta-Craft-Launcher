package com.qcl.launcher.skin.gltf

import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 单精度四元数（w, x, y, z），用于 GLTF 节点旋转与动画关键帧插值。
 * GLTF 的 rotation 数组按 (x, y, z, w) 存储，解析时转换为本类顺序。
 */
class Quat(val w: Float, val x: Float, val y: Float, val z: Float) {

    fun multiply(o: Quat): Quat = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w
    )

    /**
     * ★ 1.6.6：共轭（对单位四元数即逆旋转）。
     *
     * <p>层级换算要用：{@code local = inv(parentAbs) × childAbs}。
     */
    fun inverse(): Quat = Quat(w, -x, -y, -z)

    /** ★ 1.6.6：用本四元数旋转一个向量（v' = q · v · q⁻¹）。 */
    fun rotate(v: FloatArray): FloatArray {
        val vx = v[0]; val vy = v[1]; val vz = v[2]
        // t = 2 * (q_vec × v)
        val tx = 2f * (y * vz - z * vy)
        val ty = 2f * (z * vx - x * vz)
        val tz = 2f * (x * vy - y * vx)
        // v' = v + w*t + q_vec × t
        return floatArrayOf(
            vx + w * tx + (y * tz - z * ty),
            vy + w * ty + (z * tx - x * tz),
            vz + w * tz + (x * ty - y * tx)
        )
    }

    fun normalized(): Quat {
        val len = sqrt(w * w + x * x + y * y + z * z)
        return Quat(w / len, x / len, y / len, z / len)
    }

    /**
     * 把旋转矩阵的三列写入列主序 4x4 矩阵的旋转区，并乘以各轴缩放，
     * 平移与末行由调用方填充。
     */
    fun writeRotationTo(m: FloatArray, offset: Int, sx: Float, sy: Float, sz: Float) {
        val xx = x * x
        val yy = y * y
        val zz = z * z
        val xy = x * y
        val xz = x * z
        val yz = y * z
        val wx = w * x
        val wy = w * y
        val wz = w * z
        m[offset] = (1f - 2f * (yy + zz)) * sx
        m[offset + 1] = (2f * (xy + wz)) * sx
        m[offset + 2] = (2f * (xz - wy)) * sx
        m[offset + 4] = (2f * (xy - wz)) * sy
        m[offset + 5] = (1f - 2f * (xx + zz)) * sy
        m[offset + 6] = (2f * (yz + wx)) * sy
        m[offset + 8] = (2f * (xz + wy)) * sz
        m[offset + 9] = (2f * (yz - wx)) * sz
        m[offset + 10] = (1f - 2f * (xx + yy)) * sz
    }

    /**
     * ★ 1.6.6：四元数 → 欧拉角（弧度），返回 [x, y, z]，合成顺序 YXZ。
     *
     * <p>与 {@link #fromEulerYXZ} 互逆。游泳动画的 slerp 结果靠它转回欧拉角。
     */
    fun toEulerXYZ(): FloatArray {
        val n = kotlin.math.sqrt(w * w + x * x + y * y + z * z)
        val qw = w / n; val qx = x / n; val qy = y / n; val qz = z / n
        // R = Rx·Ry·Rz 的矩阵元素
        val m02 = 2f * (qx * qz + qw * qy)
        val m12 = 2f * (qy * qz - qw * qx)
        val m22 = 1f - 2f * (qx * qx + qy * qy)
        val m01 = 2f * (qx * qy - qw * qz)
        val m00 = 1f - 2f * (qy * qy + qz * qz)
        val ry = kotlin.math.asin(m02.coerceIn(-1f, 1f))
        return if (kotlin.math.abs(m02) < 0.9999f) {
            floatArrayOf(kotlin.math.atan2(-m12, m22), ry, kotlin.math.atan2(-m01, m00))
        } else {
            floatArrayOf(0f, ry, kotlin.math.atan2(m12, m22))
        }
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)

        /**
         * ★ 1.6.6：欧拉角 → 四元数，**顺序 Y → X → Z**（YXZ）。
         *
         * <p>为什么要这个：FCL 的程序化动画（走 / 跑 / 挥手 …）都是按欧拉角写骨骼
         * （{@code leftArm.rotationX = ...}），而 QCL 的 glTF 节点存的是四元数。
         * 有了这条转换，动画公式可以一行对一行照抄，不用重写数学。
         *
         * <p>YXZ 与 Blockbench 导出的 Minecraft 模型、skinview3d 的姿态语义一致：
         * 先绕 Y 转头，再绕 X 抬臂/摆腿，最后绕 Z 做侧摆。
         */
        fun fromEulerXYZ(rx: Float, ry: Float, rz: Float): Quat {
            // 合成顺序 **Rx · Ry · Rz** —— 与 FCL 的 drawPart() 完全一致：
            //   Matrix.rotateM(m, 0, deg(rx), 1,0,0)
            //   Matrix.rotateM(m, 0, deg(ry), 0,1,0)
            //   Matrix.rotateM(m, 0, deg(rz), 0,0,1)
            // Android 的 rotateM 是右乘，连起来就是 M = Rx·Ry·Rz。
            val hx = rx * 0.5f
            val hy = ry * 0.5f
            val hz = rz * 0.5f
            val qx = Quat(kotlin.math.cos(hx), kotlin.math.sin(hx), 0f, 0f)
            val qy = Quat(kotlin.math.cos(hy), 0f, kotlin.math.sin(hy), 0f)
            val qz = Quat(kotlin.math.cos(hz), 0f, 0f, kotlin.math.sin(hz))
            return qx.multiply(qy).multiply(qz).normalized()
        }

        /** 球面插值（短路径），角度极近时退化为线性插值后归一化 */
        fun slerp(from: Quat, to: Quat, t: Float): Quat {
            var dot = from.w * to.w + from.x * to.x + from.y * to.y + from.z * to.z
            var w = to.w
            var x = to.x
            var y = to.y
            var z = to.z
            if (dot < 0f) {
                dot = -dot
                w = -w
                x = -x
                y = -y
                z = -z
            }
            if (dot > 0.9995f) {
                val q = Quat(
                    from.w + (w - from.w) * t, from.x + (x - from.x) * t,
                    from.y + (y - from.y) * t, from.z + (z - from.z) * t
                )
                return q.normalized()
            }
            val theta0 = acos(dot)
            val theta = theta0 * t
            val sinTheta0 = sin(theta0)
            val s0 = sin(theta0 - theta) / sinTheta0
            val s1 = sin(theta) / sinTheta0
            return Quat(
                from.w * s0 + w * s1,
                from.x * s0 + x * s1,
                from.y * s0 + y * s1,
                from.z * s0 + z * s1
            )
        }

        /** ★ 1.6.6：绕任意轴旋转（游泳关键帧用）。 */
        fun fromAxisAngle(ax: Float, ay: Float, az: Float, angleRad: Float): Quat {
            val h = angleRad * 0.5f
            val s = kotlin.math.sin(h)
            return Quat(kotlin.math.cos(h), ax * s, ay * s, az * s)
        }

        /** ★ 1.6.6：四元数 → 欧拉角，返回 [x, y, z]（YXZ 序，与 fromEulerYXZ 互逆）。 */
        fun toEulerXYZ(q: Quat): FloatArray {
            // 归一化，避免累积误差
            val n = kotlin.math.sqrt(q.w * q.w + q.x * q.x + q.y * q.y + q.z * q.z)
            val w = q.w / n; val x = q.x / n; val y = q.y / n; val z = q.z / n
            // 旋转矩阵元素
            val m00 = 1 - 2 * (y * y + z * z)
            val m01 = 2 * (x * y - w * z)
            val m02 = 2 * (x * z + w * y)
            val m12 = 2 * (y * z - w * x)
            val m22 = 1 - 2 * (x * x + y * y)
            val m10 = 2 * (x * y + w * z)
            val m11 = 1 - 2 * (x * x + z * z)
            val ry = kotlin.math.asin((-m02).coerceIn(-1f, 1f))
            val rx = kotlin.math.atan2(m12, m22)
            val rz = kotlin.math.atan2(m01, m00)
            return floatArrayOf(rx, ry, rz)
        }
    }
}

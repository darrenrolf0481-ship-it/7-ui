package com.seven.companion.ui.scene3d

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Holds interleaved position (3 floats) + normal (3 floats) geometry data ready to upload to OpenGL ES 3.0.
 */
class ProceduralMeshData(
    val vertices: FloatArray,
    val indices: ShortArray
) {
    fun toVertexBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertices)
                position(0)
            }

    fun toIndexBuffer(): ShortBuffer =
        ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(indices)
                position(0)
            }
}

/**
 * GPU-backed mesh handle bound via VBO + IBO for zero-allocation 60fps draw calls.
 */
class GpuMesh(data: ProceduralMeshData) {
    val vboId: Int
    val iboId: Int
    val indexCount: Int = data.indices.size

    init {
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        vboId = buffers[0]
        iboId = buffers[1]

        val vb = data.toVertexBuffer()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            data.vertices.size * 4,
            vb,
            GLES30.GL_STATIC_DRAW
        )

        val ib = data.toIndexBuffer()
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES30.glBufferData(
            GLES30.GL_ELEMENT_ARRAY_BUFFER,
            data.indices.size * 2,
            ib,
            GLES30.GL_STATIC_DRAW
        )

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun draw(posLoc: Int, normLoc: Int) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)

        val stride = 6 * 4
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(normLoc)
        GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)

        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }
}

/**
 * Procedural 3D mesh builders used to assemble composite multi-part 3D sanctuary models.
 */
object ProceduralMeshFactory {

    fun buildEllipsoid(
        rx: Float,
        ry: Float,
        rz: Float,
        stacks: Int = 18,
        slices: Int = 24
    ): ProceduralMeshData {
        val verts = ArrayList<Float>((stacks + 1) * (slices + 1) * 6)
        val idx = ArrayList<Short>(stacks * slices * 6)

        for (i in 0..stacks) {
            val phi = PI * i.toDouble() / stacks.toDouble()
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()

            for (j in 0..slices) {
                val theta = 2.0 * PI * j.toDouble() / slices.toDouble()
                val sinTheta = sin(theta).toFloat()
                val cosTheta = cos(theta).toFloat()

                val px = rx * sinPhi * cosTheta
                val py = ry * cosPhi
                val pz = rz * sinPhi * sinTheta

                var nx = (sinPhi * cosTheta) / rx.coerceAtLeast(0.001f)
                var ny = cosPhi / ry.coerceAtLeast(0.001f)
                var nz = (sinPhi * sinTheta) / rz.coerceAtLeast(0.001f)
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
                nx /= len
                ny /= len
                nz /= len

                verts.add(px); verts.add(py); verts.add(pz)
                verts.add(nx); verts.add(ny); verts.add(nz)
            }
        }

        val ring = slices + 1
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = (i * ring + j).toShort()
                val b = ((i + 1) * ring + j).toShort()
                val c = ((i + 1) * ring + j + 1).toShort()
                val d = (i * ring + j + 1).toShort()
                idx.add(a); idx.add(b); idx.add(d)
                idx.add(b); idx.add(c); idx.add(d)
            }
        }
        return ProceduralMeshData(verts.toFloatArray(), idx.toShortArray())
    }

    fun buildFrustum(
        bottomRadius: Float,
        topRadius: Float,
        height: Float,
        sides: Int = 8,
        flatShaded: Boolean = true
    ): ProceduralMeshData {
        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()
        val halfH = height * 0.5f

        fun addVert(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float): Short {
            val id = (verts.size / 6).toShort()
            verts.add(px); verts.add(py); verts.add(pz)
            verts.add(nx); verts.add(ny); verts.add(nz)
            return id
        }

        val slopeY = (bottomRadius - topRadius) / height.coerceAtLeast(0.001f)
        for (i in 0 until sides) {
            val a0 = 2.0 * PI * i / sides
            val a1 = 2.0 * PI * (i + 1) / sides
            val mid = (a0 + a1) * 0.5

            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()

            val nx0 = if (flatShaded) cos(mid).toFloat() else c0
            val nz0 = if (flatShaded) sin(mid).toFloat() else s0
            val nx1 = if (flatShaded) cos(mid).toFloat() else c1
            val nz1 = if (flatShaded) sin(mid).toFloat() else s1

            val len0 = sqrt(nx0 * nx0 + slopeY * slopeY + nz0 * nz0).coerceAtLeast(0.0001f)
            val len1 = sqrt(nx1 * nx1 + slopeY * slopeY + nz1 * nz1).coerceAtLeast(0.0001f)

            val b0 = addVert(bottomRadius * c0, -halfH, bottomRadius * s0, nx0 / len0, slopeY / len0, nz0 / len0)
            val b1 = addVert(bottomRadius * c1, -halfH, bottomRadius * s1, nx1 / len1, slopeY / len1, nz1 / len1)
            val t1 = addVert(topRadius * c1, halfH, topRadius * s1, nx1 / len1, slopeY / len1, nz1 / len1)
            val t0 = addVert(topRadius * c0, halfH, topRadius * s0, nx0 / len0, slopeY / len0, nz0 / len0)

            idx.add(b0); idx.add(t0); idx.add(t1)
            idx.add(b0); idx.add(t1); idx.add(b1)
        }

        // Top cap
        if (topRadius > 0.001f) {
            val centerTop = addVert(0f, halfH, 0f, 0f, 1f, 0f)
            val startTop = (verts.size / 6)
            for (i in 0..sides) {
                val a = 2.0 * PI * i / sides
                addVert(topRadius * cos(a).toFloat(), halfH, topRadius * sin(a).toFloat(), 0f, 1f, 0f)
            }
            for (i in 0 until sides) {
                idx.add(centerTop)
                idx.add((startTop + i + 1).toShort())
                idx.add((startTop + i).toShort())
            }
        }

        // Bottom cap
        if (bottomRadius > 0.001f) {
            val centerBot = addVert(0f, -halfH, 0f, 0f, -1f, 0f)
            val startBot = (verts.size / 6)
            for (i in 0..sides) {
                val a = 2.0 * PI * i / sides
                addVert(bottomRadius * cos(a).toFloat(), -halfH, bottomRadius * sin(a).toFloat(), 0f, -1f, 0f)
            }
            for (i in 0 until sides) {
                idx.add(centerBot)
                idx.add((startBot + i).toShort())
                idx.add((startBot + i + 1).toShort())
            }
        }

        return ProceduralMeshData(verts.toFloatArray(), idx.toShortArray())
    }

    fun buildTorus(
        majorRadius: Float,
        minorRadius: Float,
        majorSegments: Int = 48,
        minorSegments: Int = 14
    ): ProceduralMeshData {
        val verts = ArrayList<Float>((majorSegments + 1) * (minorSegments + 1) * 6)
        val idx = ArrayList<Short>(majorSegments * minorSegments * 6)

        for (i in 0..majorSegments) {
            val u = 2.0 * PI * i / majorSegments
            val cu = cos(u).toFloat()
            val su = sin(u).toFloat()

            for (j in 0..minorSegments) {
                val v = 2.0 * PI * j / minorSegments
                val cv = cos(v).toFloat()
                val sv = sin(v).toFloat()

                val r = majorRadius + minorRadius * cv
                val px = r * cu
                val py = minorRadius * sv
                val pz = r * su

                val nx = cv * cu
                val ny = sv
                val nz = cv * su

                verts.add(px); verts.add(py); verts.add(pz)
                verts.add(nx); verts.add(ny); verts.add(nz)
            }
        }

        val ring = minorSegments + 1
        for (i in 0 until majorSegments) {
            for (j in 0 until minorSegments) {
                val a = (i * ring + j).toShort()
                val b = ((i + 1) * ring + j).toShort()
                val c = ((i + 1) * ring + j + 1).toShort()
                val d = (i * ring + j + 1).toShort()
                idx.add(a); idx.add(b); idx.add(d)
                idx.add(b); idx.add(c); idx.add(d)
            }
        }
        return ProceduralMeshData(verts.toFloatArray(), idx.toShortArray())
    }

    fun buildCrystalObelisk(radius: Float, halfHeight: Float, sides: Int = 6): ProceduralMeshData {
        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()

        fun addTri(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float
        ) {
            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
            nx /= len; ny /= len; nz /= len

            val base = (verts.size / 6).toShort()
            verts.add(ax); verts.add(ay); verts.add(az); verts.add(nx); verts.add(ny); verts.add(nz)
            verts.add(bx); verts.add(by); verts.add(bz); verts.add(nx); verts.add(ny); verts.add(nz)
            verts.add(cx); verts.add(cy); verts.add(cz); verts.add(nx); verts.add(ny); verts.add(nz)
            idx.add(base); idx.add((base + 1).toShort()); idx.add((base + 2).toShort())
        }

        for (i in 0 until sides) {
            val a0 = 2.0 * PI * i / sides
            val a1 = 2.0 * PI * (i + 1) / sides
            val x0 = radius * cos(a0).toFloat()
            val z0 = radius * sin(a0).toFloat()
            val x1 = radius * cos(a1).toFloat()
            val z1 = radius * sin(a1).toFloat()

            // Upper pyramid facet
            addTri(0f, halfHeight, 0f, x1, 0f, z1, x0, 0f, z0)
            // Lower inverted pyramid facet
            addTri(0f, -halfHeight, 0f, x0, 0f, z0, x1, 0f, z1)
        }
        return ProceduralMeshData(verts.toFloatArray(), idx.toShortArray())
    }

    fun buildGroundDisc(radius: Float, rings: Int = 10, slices: Int = 48): ProceduralMeshData {
        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()

        verts.add(0f); verts.add(0f); verts.add(0f)
        verts.add(0f); verts.add(1f); verts.add(0f)

        for (r in 1..rings) {
            val frac = r.toFloat() / rings.toFloat()
            val rad = radius * frac * frac
            for (s in 0 until slices) {
                val a = 2.0 * PI * s / slices
                verts.add(rad * cos(a).toFloat())
                verts.add(0f)
                verts.add(rad * sin(a).toFloat())
                verts.add(0f); verts.add(1f); verts.add(0f)
            }
        }

        for (s in 0 until slices) {
            val next = (s + 1) % slices
            idx.add(0)
            idx.add((1 + next).toShort())
            idx.add((1 + s).toShort())
        }

        for (r in 1 until rings) {
            val innerStart = 1 + (r - 1) * slices
            val outerStart = 1 + r * slices
            for (s in 0 until slices) {
                val next = (s + 1) % slices
                val i0 = (innerStart + s).toShort()
                val i1 = (innerStart + next).toShort()
                val o0 = (outerStart + s).toShort()
                val o1 = (outerStart + next).toShort()
                idx.add(i0); idx.add(i1); idx.add(o1)
                idx.add(i0); idx.add(o1); idx.add(o0)
            }
        }

        return ProceduralMeshData(verts.toFloatArray(), idx.toShortArray())
    }
}

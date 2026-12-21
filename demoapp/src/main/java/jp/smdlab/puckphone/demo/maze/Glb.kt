package jp.smdlab.puckphone.demo.maze

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin

/** A surface's look: glTF's metallic-roughness material. Colour components 0 to 1. */
data class Look(val red: Float, val green: Float, val blue: Float, val metallic: Float, val roughness: Float)

/** Triangles with normals, built up by [box] and [sphere]; counter-clockwise seen from outside. */
class MeshBuilder {
    private val positions = ArrayList<Float>()
    private val normals = ArrayList<Float>()
    private val indices = ArrayList<Int>()

    val vertexCount: Int
        get() = positions.size / 3

    /** An axis-aligned box from ([x0], [y0], [z0]) to ([x1], [y1], [z1]). */
    fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float): MeshBuilder {
        val lo = floatArrayOf(minOf(x0, x1), minOf(y0, y1), minOf(z0, z1))
        val hi = floatArrayOf(maxOf(x0, x1), maxOf(y0, y1), maxOf(z0, z1))
        for (axis in 0..2) for (positive in listOf(true, false)) {
            // u × v points along the face's normal
            val (u, v) = if (positive) (axis + 1) % 3 to (axis + 2) % 3 else (axis + 2) % 3 to (axis + 1) % 3
            val normal = FloatArray(3).also { it[axis] = if (positive) 1f else -1f }
            val base = vertexCount
            for ((cu, cv) in listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)) {
                val p = FloatArray(3)
                p[axis] = if (positive) hi[axis] else lo[axis]
                p[u] = if (cu == 0) lo[u] else hi[u]
                p[v] = if (cv == 0) lo[v] else hi[v]
                add(p, normal)
            }
            indices += listOf(base, base + 1, base + 2, base, base + 2, base + 3)
        }
        return this
    }

    /** A sphere of [radius] around ([cx], [cy], [cz]). */
    fun sphere(cx: Float, cy: Float, cz: Float, radius: Float, segments: Int = 24, rings: Int = 16): MeshBuilder {
        val base = vertexCount
        for (i in 0..rings) {
            val theta = Math.PI * i / rings
            for (j in 0..segments) {
                val phi = 2 * Math.PI * j / segments
                val n = floatArrayOf((sin(theta) * cos(phi)).toFloat(), cos(theta).toFloat(), (sin(theta) * sin(phi)).toFloat())
                add(floatArrayOf(cx + radius * n[0], cy + radius * n[1], cz + radius * n[2]), n)
            }
        }
        for (i in 0 until rings) for (j in 0 until segments) {
            val a = base + i * (segments + 1) + j
            val b = a + segments + 1
            indices += listOf(a, a + 1, b, a + 1, b + 1, b)
        }
        return this
    }

    private fun add(p: FloatArray, n: FloatArray) {
        p.forEach { positions += it }
        n.forEach { normals += it }
    }

    fun build(look: Look) = Mesh(positions.toFloatArray(), normals.toFloatArray(), indices.toIntArray(), look)
}

class Mesh(val positions: FloatArray, val normals: FloatArray, val indices: IntArray, val look: Look)

/** Writes meshes as one glTF binary (.glb), each its own node at the origin. */
object Glb {
    private const val MAGIC = 0x46546C67 // "glTF"
    private const val JSON_CHUNK = 0x4E4F534A
    private const val BIN_CHUNK = 0x004E4942
    private const val FLOAT = 5126
    private const val UNSIGNED_INT = 5125
    private const val ARRAY_BUFFER = 34962
    private const val ELEMENT_ARRAY_BUFFER = 34963

    fun write(meshes: List<Mesh>): ByteArray {
        require(meshes.isNotEmpty()) { "no meshes" }
        val bin = ByteBuffer.allocate(meshes.sumOf { (it.positions.size + it.normals.size + it.indices.size) * 4 })
            .order(ByteOrder.LITTLE_ENDIAN)
        val views = ArrayList<String>()
        val accessors = ArrayList<String>()
        val meshJson = ArrayList<String>()
        val materials = ArrayList<String>()
        meshes.forEachIndexed { m, mesh ->
            val first = accessors.size
            fun view(bytes: Int, target: Int) {
                views += """{"buffer":0,"byteOffset":${bin.position() - bytes},"byteLength":$bytes,"target":$target}"""
            }
            mesh.positions.forEach { bin.putFloat(it) }
            view(mesh.positions.size * 4, ARRAY_BUFFER)
            val count = mesh.positions.size / 3
            val min = (0..2).map { a -> (0 until count).minOf { mesh.positions[it * 3 + a] } }
            val max = (0..2).map { a -> (0 until count).maxOf { mesh.positions[it * 3 + a] } }
            accessors += """{"bufferView":${views.size - 1},"componentType":$FLOAT,"count":$count,"type":"VEC3","min":${min.json()},"max":${max.json()}}"""
            mesh.normals.forEach { bin.putFloat(it) }
            view(mesh.normals.size * 4, ARRAY_BUFFER)
            accessors += """{"bufferView":${views.size - 1},"componentType":$FLOAT,"count":$count,"type":"VEC3"}"""
            mesh.indices.forEach { bin.putInt(it) }
            view(mesh.indices.size * 4, ELEMENT_ARRAY_BUFFER)
            accessors += """{"bufferView":${views.size - 1},"componentType":$UNSIGNED_INT,"count":${mesh.indices.size},"type":"SCALAR"}"""
            meshJson += """{"primitives":[{"attributes":{"POSITION":$first,"NORMAL":${first + 1}},"indices":${first + 2},"material":$m}]}"""
            val l = mesh.look
            materials += """{"pbrMetallicRoughness":{"baseColorFactor":${listOf(l.red, l.green, l.blue, 1f).json()},"metallicFactor":${l.metallic},"roughnessFactor":${l.roughness}}}"""
        }
        val json = """{"asset":{"version":"2.0","generator":"PuckPhone maze"},"scene":0,"scenes":[{"nodes":${meshes.indices.toList()}}],""" +
            """"nodes":[${meshes.indices.joinToString { """{"mesh":$it}""" }}],"meshes":[${meshJson.joinToString(",")}],""" +
            """"materials":[${materials.joinToString(",")}],"accessors":[${accessors.joinToString(",")}],""" +
            """"bufferViews":[${views.joinToString(",")}],"buffers":[{"byteLength":${bin.capacity()}}]}"""
        val jsonBytes = pad(json.toByteArray(Charsets.UTF_8), ' '.code.toByte())
        val binBytes = pad(bin.array(), 0)
        val out = ByteBuffer.allocate(12 + 8 + jsonBytes.size + 8 + binBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(MAGIC).putInt(2).putInt(out.capacity())
        out.putInt(jsonBytes.size).putInt(JSON_CHUNK).put(jsonBytes)
        out.putInt(binBytes.size).putInt(BIN_CHUNK).put(binBytes)
        return out.array()
    }

    private fun List<Float>.json() = joinToString(",", "[", "]")

    /** Chunks are 4-byte aligned. */
    private fun pad(bytes: ByteArray, filler: Byte): ByteArray {
        val size = (bytes.size + 3) / 4 * 4
        return ByteArray(size) { if (it < bytes.size) bytes[it] else filler }
    }
}

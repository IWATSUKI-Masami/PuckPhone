package jp.smdlab.puckphone.demo.maze

/**
 * The maze in 3D for the host to stand on the puck's screen: its walls rising out of the screen and the steel ball
 * rolling between them. Built in the screen's pixels (+x right, +y up the screen, +z out of it), as the host's
 * puck models are.
 */
object Maze3d {
    /** Taller than the ball (0.6 cells across), so it rolls between walls, not over them. */
    const val WALL_HEIGHT_CELLS = 0.7f
    const val WALL_THICKNESS_CELLS = 0.12f
    /** Light colours: dark ones vanish on the see-through glasses. */
    val WALL_LOOK = Look(0.80f, 0.86f, 0.96f, metallic = 0f, roughness = 0.55f)
    val BALL_LOOK = Look(0.88f, 0.89f, 0.92f, metallic = 0.8f, roughness = 0.25f)

    /**
     * The walls as one model, built around the screen's centre (so it is put there).
     * @param toScreen a point in cells to the screen's pixels (x right, y down)
     */
    fun walls(segments: List<Segment>, toScreen: (Vec2) -> Vec2, cellPx: Float, widthPx: Int, heightPx: Int): ByteArray {
        val half = WALL_THICKNESS_CELLS * cellPx / 2f
        val top = WALL_HEIGHT_CELLS * cellPx
        val mesh = MeshBuilder()
        for (s in segments) {
            val a = toScreen(s.a)
            val b = toScreen(s.b)
            // Screen y runs down, the model's y up
            mesh.box(
                minOf(a.x, b.x) - half - widthPx / 2f, heightPx / 2f - (minOf(a.y, b.y) - half), 0f,
                maxOf(a.x, b.x) + half - widthPx / 2f, heightPx / 2f - (maxOf(a.y, b.y) + half), top,
            )
        }
        return Glb.write(listOf(mesh.build(WALL_LOOK)))
    }

    /** The ball, built around its centre. */
    fun ball(radiusPx: Float): ByteArray = Glb.write(listOf(MeshBuilder().sphere(0f, 0f, 0f, radiusPx).build(BALL_LOOK)))
}

package tv.santatracker.core

/** World land outlines as rings of (lng, lat) pairs, packed as [lng0, lat0, lng1, lat1, ...]. */
class Land(val rings: List<FloatArray>) {
    companion object {
        fun parse(text: String): Land = Land(
            text.lineSequence()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line ->
                    val pts = line.trim().split(' ')
                    FloatArray(pts.size * 2).also { out ->
                        pts.forEachIndexed { i, p ->
                            val comma = p.indexOf(',')
                            out[2 * i] = p.substring(0, comma).toFloat()
                            out[2 * i + 1] = p.substring(comma + 1).toFloat()
                        }
                    }
                }
                .toList()
        )
    }
}

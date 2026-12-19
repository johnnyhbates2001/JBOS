package dev.jbos.xtream

object Fixtures {
    fun text(name: String): String =
        requireNotNull(javaClass.classLoader.getResource("fixtures/$name")) { "Missing fixture $name" }.readText()

    fun stream(name: String) =
        requireNotNull(javaClass.classLoader.getResourceAsStream("fixtures/$name")) { "Missing fixture $name" }
}

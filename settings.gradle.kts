(1..300).forEach {
    include("p$it")
    // Gradle 9 rejects a project whose directory does not exist.
    file("p$it").mkdirs()
}

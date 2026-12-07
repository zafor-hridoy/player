package com.example.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HardcodedColorTest {

    private fun resolveMainJavaDir(): File {
        val candidates = listOf(
            File("app/src/main/java"),
            File("src/main/java")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate main java directory from ${File(".").absolutePath}")
    }

    @Test
    fun `no hardcoded color literals exist outside ui theme package`() {
        val mainJavaDir = resolveMainJavaDir()
        val forbiddenRegex = Regex(
            """Color\s*\(\s*0x|Color\s*\.\s*(White|Black|Gray|LightGray|DarkGray|Red|Blue|Green|Yellow|Cyan|Magenta|Transparent)\b|parseColor\s*\("""
        )

        val violations = mutableListOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { file ->
                val normalized = file.path.replace('\\', '/')
                !normalized.contains("/ui/theme/")
            }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("//") && !trimmed.startsWith("*") && forbiddenRegex.containsMatchIn(line)) {
                        violations.add("${file.path}:${idx + 1}: $trimmed")
                    }
                }
            }

        assertTrue(
            "Found hardcoded color literals outside ui/theme:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}

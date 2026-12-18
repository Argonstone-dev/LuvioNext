package com.argon.luvionxt

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Guards against D8 debug-mode register-allocation VerifyErrors (ART rejects
 * methods when register spills past v255 mis-assign a register type).
 *
 * Scans the compiled devDebug APK whenever it exists and fails if any method in
 * `com.argon.luvionxt.*` exceeds [DEFAULT_MAX_REGISTERS] (or its explicit
 * shrinking legacy budget in [LEGACY_SHRINKING_BUDGETS]).
 */
class DexRegisterBudgetTest {

    @Test
    fun noMethodExceedsSafeDexRegisterBudget() {
        val apk = findDevDebugApk()
        assumeTrue(
            "Skipping DEX register audit (devDebug APK not built yet — run :app:assembleDevDebug first)",
            apk != null,
        )

        val violations = mutableListOf<String>()
        ZipFile(apk!!).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.name.endsWith(".dex")) continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                for (method in parseBitchordMethods(bytes)) {
                    val key = "${method.className}.${method.methodName}"
                    val budget = legacyBudgetFor(key) ?: DEFAULT_MAX_REGISTERS
                    if (method.registers > budget) {
                        violations += "regs=${method.registers} (budget=$budget, ins=${method.ins}, insns=${method.insns}) $key"
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            fail(
                "DEX register budget exceeded (risk of D8 debug VerifyError past v255):\n" +
                    violations.sorted().joinToString("\n") +
                    "\nExtract state holders (Args/Prefs/Modals) or sibling @Composable helpers instead of growing large functions.",
            )
        }
    }

    private fun findDevDebugApk(): File? {
        val dirs = listOf(
            File("build/outputs/apk/dev/debug"),
            File("app/build/outputs/apk/dev/debug"),
        )
        return dirs
            .filter { it.isDirectory }
            .flatMap { it.listFiles()?.toList().orEmpty() }
            .filter { it.isFile && it.name.endsWith(".apk") }
            .maxByOrNull { it.lastModified() }
    }

    private data class DexMethodInfo(
        val className: String,
        val methodName: String,
        val registers: Int,
        val ins: Int,
        val insns: Int,
    )

    private fun parseBitchordMethods(data: ByteArray): List<DexMethodInfo> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsOff = buf.getInt(60)
        val typeIdsOff = buf.getInt(68)
        val methodIdsOff = buf.getInt(92)
        val classDefsSize = buf.getInt(96)
        val classDefsOff = buf.getInt(100)

        fun readUleb128(posRef: IntArray): Int {
            var result = 0
            var shift = 0
            while (true) {
                val b = data[posRef[0]++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return result
        }

        fun getString(idx: Int): String {
            val off = buf.getInt(stringIdsOff + idx * 4)
            val posRef = intArrayOf(off)
            readUleb128(posRef) // utf16_size
            val start = posRef[0]
            var end = start
            while (end < data.size && data[end].toInt() != 0) end++
            return String(data, start, end - start, Charsets.UTF_8)
        }

        fun getType(idx: Int): String = getString(buf.getInt(typeIdsOff + idx * 4))

        val out = mutableListOf<DexMethodInfo>()
        for (i in 0 until classDefsSize) {
            val base = classDefsOff + i * 32
            val classIdx = buf.getInt(base)
            val classDataOff = buf.getInt(base + 24)
            if (classDataOff == 0) continue
            val descriptor = getType(classIdx)
            if (!descriptor.startsWith("Lcom/argon/luvionxt/")) continue
            val className = descriptor.substring(1, descriptor.length - 1).replace('/', '.')

            val pos = intArrayOf(classDataOff)
            val staticFields = readUleb128(pos)
            val instanceFields = readUleb128(pos)
            val directMethods = readUleb128(pos)
            val virtualMethods = readUleb128(pos)

            repeat(staticFields + instanceFields) {
                readUleb128(pos)
                readUleb128(pos)
            }

            for (count in intArrayOf(directMethods, virtualMethods)) {
                var methodIdx = 0
                repeat(count) {
                    methodIdx += readUleb128(pos)
                    readUleb128(pos) // access_flags
                    val codeOff = readUleb128(pos)
                    if (codeOff != 0) {
                        val regs = buf.getShort(codeOff).toInt() and 0xFFFF
                        val ins = buf.getShort(codeOff + 2).toInt() and 0xFFFF
                        val insns = buf.getInt(codeOff + 12)
                        if (regs > DEFAULT_MAX_REGISTERS) {
                            val nameIdx = buf.getInt(methodIdsOff + methodIdx * 8 + 4)
                            out += DexMethodInfo(className, getString(nameIdx), regs, ins, insns)
                        }
                    }
                }
            }
        }
        return out
    }

    private companion object {
        /** 15-register safety margin below the 255-register 8-bit DEX boundary. */
        const val DEFAULT_MAX_REGISTERS = 240

        /**
         * Temporary shrinking ceilings for legacy giant composables (`MainActivity.BitChordApp`).
         * Never raise these numbers — lower them whenever code is extracted.
         */
        fun legacyBudgetFor(key: String): Int? = when {
            key == "com.argon.luvionxt.MainActivityKt.BitChordApp-o3XDK20" -> 474
            key.startsWith("com.argon.luvionxt.MainActivityKt.BitChordApp_o3XDK20\$lambda\$") -> 274
            key.startsWith("com.argon.luvionxt.MainActivityKt\$\$ExternalSyntheticLambda") -> 267
            else -> null
        }
    }
}

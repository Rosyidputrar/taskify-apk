package com.rosyidputrar.taskify.core.domain

import com.rosyidputrar.taskify.core.domain.backup.BackupFile
import com.rosyidputrar.taskify.core.domain.backup.BackupFileException
import com.rosyidputrar.taskify.core.domain.backup.BackupFileException.Kind
import com.rosyidputrar.taskify.core.domain.backup.BackupKey
import com.rosyidputrar.taskify.core.domain.backup.BackupSnapshot
import com.rosyidputrar.taskify.core.domain.sandi.SandiCrypto
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupFileTest {
    private val text = """{"app":"taskify","rahasia":"gaji 10 juta"}""".toByteArray()
    private val key = BackupKey.create("kuda baterai staples benar", 100_000)
    private fun file(k: BackupKey = key) = BackupFile.encrypt(k, BackupFile.compress { it.write(text) })
    private fun kindOf(block: () -> Unit) = assertFailsWith<BackupFileException> { block() }.kind

    @Test fun roundTripWithPasswordAndStoredKey() {
        val f = file()
        assertFalse(f.toString(Charsets.ISO_8859_1).contains("rahasia"))
        assertContentEquals(text, BackupFile.decrypt(f, "kuda baterai staples benar"))
        val stored = assertNotNull(BackupKey.import(key.export()))
        assertTrue(BackupFile.matches(stored, f))
        assertContentEquals(text, BackupFile.decrypt(f, stored))
    }

    @Test fun samePasswordInFullWidthFormOpensIt() =
        assertContentEquals(text, BackupFile.decrypt(file(BackupKey.create("ｐａｓｓ", 100_000)), "pass"))

    @Test fun everyFileUsesFreshIv() = assertFalse(file().contentEquals(file()))

    @Test fun wrongPasswordAndAnyTamperingAreRejected() {
        val f = file()
        assertEquals(Kind.WrongPassword, kindOf { BackupFile.decrypt(f, "salah") })
        // Salt (12), IV (28), isi, dan tag — semuanya diautentikasi.
        for (i in listOf(12, 30, 45, f.size - 1)) {
            val bad = f.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertEquals(Kind.WrongPassword, kindOf { BackupFile.decrypt(bad, key) }, "byte $i")
        }
    }

    @Test fun hostileOrForeignFilesFailFast() {
        assertEquals(Kind.NotBackup, kindOf { BackupFile.decrypt("PK\u0003\u0004 bukan backup".toByteArray(), "x") })
        assertEquals(Kind.Unsupported, kindOf { BackupFile.decrypt(file().also { it[7] = '2'.code.toByte() }, "x") })
        assertEquals(Kind.Corrupt, kindOf { BackupFile.decrypt(file().copyOf(20), "x") })
        // Iterasi 2 miliar: ditolak, bukan dihitung.
        val slow = file().also { it[8] = 0x7f }
        assertEquals(Kind.Corrupt, kindOf { BackupFile.decrypt(slow, "x") })
    }

    @Test fun damagedStoredKeyIsNull() {
        assertNull(BackupKey.import(ByteArray(3)))
        assertNull(BackupKey.import(ByteArray(52)))
    }

    @Test fun snapshotRejectsOtherJson() {
        assertEquals(Kind.NotBackup, kindOf { BackupSnapshot.parse("[1,2]".toByteArray()) })
        assertEquals(Kind.NotBackup, kindOf { BackupSnapshot.parse("""{"app":"lain"}""".toByteArray()) })
        assertEquals(Kind.Unsupported, kindOf { BackupSnapshot.parse("""{"app":"taskify","format":2,"tables":{}}""".toByteArray()) })
        // Baris tanpa id UUID diabaikan.
        assertTrue(BackupSnapshot.parse("""{"app":"taskify","format":1,"tables":{"tasks":[{"id":"x' OR 1"},{"title":"y"}]}}""".toByteArray()).rows("tasks").isEmpty())
    }

    @Test fun oversizedContentIsRefusedWhileUnpacking() {
        val key = BackupKey.create("sandi backup", SandiCrypto.MIN_ITERATIONS)
        val file = BackupFile.encrypt(key, BackupFile.compress { it.write(ByteArray(300_000)) })
        val e = assertFailsWith<BackupFileException> { BackupFile.decrypt(file, key, maxBytes = 299_999) }
        assertEquals(BackupFileException.Kind.Corrupt, e.kind)
        assertEquals(300_000, BackupFile.decrypt(file, key, maxBytes = 300_000).size)
    }
}

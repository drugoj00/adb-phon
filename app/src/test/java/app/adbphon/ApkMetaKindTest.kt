package app.adbphon

import org.junit.Assert.assertEquals
import org.junit.Test

/** 39.0: вид установки по коду и названию версии (снимок владелицы: SmartLife 7.12.6 -> 7.14.3, у обоих код 2147483647). */
class ApkMetaKindTest {
    private fun meta(verName: String, verCode: Long, curName: String?, curCode: Long) =
        ApkMeta("t", "p", verName, verCode, 24, null, setOf("a"), emptySet(), curName, curCode, setOf("a"), emptySet())

    @Test fun newInstall() = assertEquals(ApkMeta.Kind.NEW, meta("1", 1, null, 0).kind)
    @Test fun update() = assertEquals(ApkMeta.Kind.UPDATE, meta("2", 2, "1", 1).kind)
    @Test fun downgrade() = assertEquals(ApkMeta.Kind.DOWNGRADE, meta("1", 1, "2", 2).kind)
    @Test fun sameReallySame() = assertEquals(ApkMeta.Kind.SAME, meta("7.14.3", 2147483647L, "7.14.3", 2147483647L).kind)
    @Test fun sameCodeOtherNameIsUpdate() = assertEquals(ApkMeta.Kind.UPDATE, meta("7.14.3", 2147483647L, "7.12.6", 2147483647L).kind)
    @Test fun olderByNameWhenCodeEqual() = org.junit.Assert.assertTrue(meta("7.12.6", 2147483647L, "7.13.3", 2147483647L).olderByName)
    @Test fun olderByNameWhenCodeHigher() = org.junit.Assert.assertTrue(meta("7.12.6", 2147483647L, "7.13.3", 887L).olderByName)
    @Test fun notOlderWhenNewerName() = org.junit.Assert.assertFalse(meta("7.14.3", 2147483647L, "7.12.6", 2147483647L).olderByName)
    @Test fun notOlderWhenSame() = org.junit.Assert.assertFalse(meta("7.14.3", 2147483647L, "7.14.3", 2147483647L).olderByName)
    @Test fun nameCompareNumeric() { org.junit.Assert.assertTrue(versionNameOlder("7.9.1", "7.10.0")); org.junit.Assert.assertFalse(versionNameOlder("abc", "7.1")) }
}

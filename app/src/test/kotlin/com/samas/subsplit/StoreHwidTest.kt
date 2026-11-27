package com.samas.subsplit

import com.samas.subsplit.core.Source
import com.samas.subsplit.core.Backup
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StoreHwidTest {
    @Test fun allIdsSurviveBackupJson() {
        val sources = listOf(
            Source("on", "", sendHwid = true, hwid = "first"),
            Source("off", "", enabled = false, hwid = "second"),
            Source("pasted", "", content = "test", hwid = "third"),
        )
        for (password in listOf("", "test-password")) {
            val packed = Backup.pack(Store.toJson(AppConfig(sources = sources)), password)
            val restored = Store.fromJson(Backup.unpack(packed, password))
            assertEquals(sources, restored.sources)
        }
    }
    @Test fun oldBackupsDoNotEnableHwid() {
        val restored = Store.fromJson(JSONObject("{\"sources\":[{\"name\":\"old\",\"url\":\"\"}]}"))
        assertFalse(restored.sources.single().sendHwid)
        assertEquals("", restored.sources.single().hwid)
    }
}

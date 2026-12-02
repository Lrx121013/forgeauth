package com.lrxstudio.forgeauth.core

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncPlaceholderTest {

    @Test
    fun `noop provider keeps interface in place`() = runBlocking {
        assertEquals("noop", NoopSyncProvider.id)
        assertEquals(Unit, NoopSyncProvider.push(VaultData()).getOrThrow())
        val r = NoopSyncProvider.pull()
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull() is NotImplementedError)
    }
}

package com.myobalance.duo

import org.junit.Assert.assertNotNull
import org.junit.Test

class SportEmgWiringTest {
    @Test fun savedReportHasAnOptionalEmgSnapshotContract() {
        assertNotNull("Saved reports need an optional EMG acquisition snapshot, not only completion-page placeholders",
            SportReport::class.java.methods.firstOrNull { it.name == "getEmg" })
    }
}

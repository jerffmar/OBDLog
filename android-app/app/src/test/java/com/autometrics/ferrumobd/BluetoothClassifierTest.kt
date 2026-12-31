package com.autometrics.ferrumobd

import android.bluetooth.BluetoothClass
import com.autometrics.ferrumobd.bt.BluetoothClassifier
import com.autometrics.ferrumobd.bt.BluetoothDeviceCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothClassifierTest {

    @Test
    fun classifiesObdScannersByName() {
        assertEquals(
            BluetoothDeviceCategory.OBD_SCANNER,
            BluetoothClassifier.classify("OBDII", BluetoothClass.Device.Major.UNCATEGORIZED),
        )
        assertEquals(
            BluetoothDeviceCategory.OBD_SCANNER,
            BluetoothClassifier.classify("ELM327 v1.5", BluetoothClass.Device.Major.UNCATEGORIZED),
        )
        assertEquals(
            BluetoothDeviceCategory.OBD_SCANNER,
            BluetoothClassifier.classify("Vgate iCar Pro", BluetoothClass.Device.Major.MISC),
        )
        assertEquals(
            BluetoothDeviceCategory.OBD_SCANNER,
            BluetoothClassifier.classify("OBDLink MX+", BluetoothClass.Device.Major.UNCATEGORIZED),
        )
    }

    @Test
    fun classifiesMediaDevicesByClassOrProfile() {
        assertEquals(
            BluetoothDeviceCategory.MEDIA,
            BluetoothClassifier.classify("Galaxy A26 5G", BluetoothClass.Device.Major.PHONE),
        )
        assertEquals(
            BluetoothDeviceCategory.MEDIA,
            BluetoothClassifier.classify("Workstation", BluetoothClass.Device.Major.COMPUTER),
        )
        assertEquals(
            BluetoothDeviceCategory.MEDIA,
            BluetoothClassifier.classify("Soundcore Q30", BluetoothClass.Device.Major.AUDIO_VIDEO),
        )
        assertEquals(
            BluetoothDeviceCategory.MEDIA,
            BluetoothClassifier.classify("My Device", 0, hasA2dpOrHfp = true),
        )
    }

    @Test
    fun manualOverrideTakesPrecedence() {
        assertEquals(
            BluetoothDeviceCategory.MEDIA,
            BluetoothClassifier.classify(
                name = "OBDII",
                majorClass = 0,
                overrideCategory = BluetoothDeviceCategory.MEDIA,
            ),
        )
        assertEquals(
            BluetoothDeviceCategory.OBD_SCANNER,
            BluetoothClassifier.classify(
                name = "Galaxy A26 5G",
                majorClass = BluetoothClass.Device.Major.PHONE,
                overrideCategory = BluetoothDeviceCategory.OBD_SCANNER,
            ),
        )
    }
}

package com.cygnus.telemetry

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build

/**
 * Strictly read-only BLE GATT telemetry listener for Yamaha Cygnus Gryphus 6.5.
 *
 * Subscribes passively to NUS TX (6E400003) notifications on an already-bonded SCCU.
 * Never writes to any RX characteristic and never performs authentication or vehicle control.
 */
@SuppressLint("MissingPermission")
class SccuBleClient(
    private val context: Context,
    private val onState: (connected: Boolean, label: String) -> Unit,
    private val onFrame: (ByteArray) -> Unit,
) {
    private var gatt: BluetoothGatt? = null
    private var receivedTelemetry = false

    fun connect(device: BluetoothDevice) {
        disconnect()
        receivedTelemetry = false
        onState(false, "CONNECTING...")
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onState(false, "GATT ERR $status")
                disconnect()
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onState(false, "DISCOVERING...")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                onState(false, "DISCONNECTED")
                disconnect()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onState(false, "SVC ERR $status")
                return
            }
            val svc = g.getService(SccuProtocol.NUS_SERVICE_UUID)
            val tx = svc?.getCharacteristic(SccuProtocol.NUS_TX_UUID)
            val cccd = tx?.getDescriptor(SccuProtocol.CCCD_UUID)
            if (tx == null || cccd == null) {
                onState(false, "NUS NOT FOUND")
                return
            }
            g.setCharacteristicNotification(tx, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onState(false, "NOTIFY ERR $status")
                return
            }
            onState(true, "LISTENING...")
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleIncoming(value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            handleIncoming(value)
        }

        private fun handleIncoming(value: ByteArray) {
            if (value.isEmpty()) return
            val fid = value[0].toInt() and 0xFF
            if (fid == 0x6B || fid == 0x6C) {
                if (!receivedTelemetry) {
                    receivedTelemetry = true
                    onState(true, "LIVE · 10 Hz")
                }
                onFrame(value)
            }
        }
    }
}

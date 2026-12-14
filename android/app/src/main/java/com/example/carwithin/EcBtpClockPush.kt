// SPDX-License-Identifier: AGPL-3.0-only
// 协议来自 MOTO-HUB（vincenzobpt/MOTO-HUB, AGPL-3.0）EcBtpProtocol.kt / EcBtpClockLab.kt。
package com.example.carwithin

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.TimeZone
import java.util.UUID

/**
 * 主动向钱江鸿150 仪表 BLE（EC-BTP）推送时间，修复熄火断电后车机时间重置。
 *
 * 官方 Carbit 的 sendSyncTime() 是 unsolicited push：仪表不会主动发时钟请求，
 * 必须 App 主动写 CMD_SYNC_TIME 帧。PXC/WiFi 的 0x10450 只更新显示、不持久化。
 *
 * 诊断日志确认仪表为 Moto-45A761，服务 FFE0/FFF0，特征 FFE1/FFF1。
 * 参考 MOTO-HUB ClockLab，轮换 3 种帧形状以覆盖不同固件。
 */
@SuppressLint("MissingPermission")
internal class EcBtpClockPush(private val context: Context, private val log: (String) -> Unit) {
    companion object {
        private const val TAG = "EcBtpClock"
        private val SERVICE_UUIDS = listOf(
            UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000b360-d6d8-c7ec-bdf0-eab1bfc6bcbc"),
            UUID.fromString("00006967-0000-1000-8000-00805f9b34fb")
        )
        private val CHAR_UUIDS = listOf(
            UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000b362-d6d8-c7ec-bdf0-eab1bfc6bcbc"),
            UUID.fromString("0000b363-d6d8-c7ec-bdf0-eab1bfc6bcbc"),
            UUID.fromString("0000b364-d6d8-c7ec-bdf0-eab1bfc6bcbc")
        )
        private const val CMD_SYNC_TIME: Byte = 0x01
        private const val CMD_QUERY_TIME: Byte = 0x55
        private const val START: Byte = 0x24
        private const val END: Byte = 0x0A.toByte()
    }

    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val gatts = mutableListOf<BluetoothGatt>()
    private val writable = mutableMapOf<String, MutableList<BluetoothGattCharacteristic>>()
    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private var round = 0
    private var active = false
    private val stopRunnable = Runnable { stop() }

    fun hasPermissions(): Boolean = EasyConnBleLink.hasPermissions(context, scan = true)

    fun start() {
        if (active) return
        if (!hasPermissions()) { say("权限不足，跳过时间推送"); return }
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) { say("蓝牙未开启，跳过时间推送"); return }
        active = true
        say("启动 EC-BTP 时间推送（60 秒，3 种帧形状轮换）")
        pendingPair(adapter)
        main.postDelayed(stopRunnable, 60_000)
        main.postDelayed(timerRunnable, 2_000)
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!active) return
            pushAll()
            main.postDelayed(this, 10_000)
        }
    }

    private fun pendingPair(adapter: BluetoothAdapter) {
        // 系统已配对设备里找 Moto-* 仪表
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        for (device in bonded) {
            val name = runCatching { device.name }.getOrNull().orEmpty()
            if (looksLikeDash(name)) connect(device)
        }
        // 也扫描未配对但广告 FFE0/FFF0 的仪表
        val ble = adapter.bluetoothLeScanner
        if (ble == null) { say("BLE 扫描不可用，仅尝试已配对设备"); return }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (!active) return
                val device = result.device ?: return
                val name = (result.scanRecord?.deviceName ?: runCatching { device.name }.getOrNull()).orEmpty().trim()
                val hasEcService = result.scanRecord?.serviceUuids?.any { u ->
                    SERVICE_UUIDS.any { it == u.uuid }
                } == true
                if (!looksLikeDash(name) && !hasEcService) return
                say("发现候选仪表 $name，连接以推送时间")
                connect(device)
            }
        }
        scanCallback = cb
        scanner = ble
        ble.startScan(cb)
        main.postDelayed({ if (active) runCatching { ble.stopScan(cb) } }, 20_000)
    }

    private fun looksLikeDash(name: String): Boolean =
        name.startsWith("Moto-", ignoreCase = true) ||
        name.contains("CARBIT", ignoreCase = true) ||
        name.contains("EASYCONN", ignoreCase = true)

    private fun connect(device: BluetoothDevice) {
        val address = device.address
        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    gatts.remove(gatt)
                    writable.remove(address)
                    runCatching { gatt.close() }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val chars = gatt.services?.flatMap { it.characteristics.orEmpty() }
                    ?.filter { c -> CHAR_UUIDS.any { it == c.uuid } }.orEmpty()
                val name = runCatching { gatt.device.name }.getOrNull().orEmpty()
                for (c in chars) {
                    val props = mutableListOf<String>()
                    if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) props.add("w")
                    if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) props.add("wNr")
                    if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) props.add("n")
                    say("$name 特征 ${c.uuid} 属性[${props.joinToString(",")}]")
                    writable.getOrPut(address) { mutableListOf() }.add(c)
                }
                if (chars.isNotEmpty()) pushAll()
            }

            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic?, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) say("写入失败 status=$status")
            }
        }
        runCatching { device.connectGatt(context, false, cb) }.getOrNull()?.let { gatts.add(it) }
    }

    private fun buildFrame(cmd: Byte, payload: ByteArray): ByteArray {
        val out = ByteArray(3 + payload.size + 2)
        out[0] = START
        out[1] = cmd
        out[2] = (payload.size + 4).toByte()
        System.arraycopy(payload, 0, out, 3, payload.size)
        var xor: Byte = 0
        for (i in 0 until out.size - 2) xor = (xor.toInt() xor out[i].toInt()).toByte()
        out[out.size - 2] = xor
        out[out.size - 1] = END
        return out
    }

    private fun frameForRound(r: Int): Pair<String, ByteArray> {
        val now = System.currentTimeMillis()
        val offset = TimeZone.getDefault().getOffset(now).toLong()
        return when (r % 3) {
            0 -> {
                val shifted = now + offset
                val payload = ByteArray(8) { i -> ((shifted ushr (i * 8)) and 0xFF).toByte() }
                "官方 epoch+offset(+${offset / 3600000}h)" to buildFrame(CMD_SYNC_TIME, payload)
            }
            1 -> {
                val payload = ByteArray(8) { i -> ((now ushr (i * 8)) and 0xFF).toByte() }
                "纯UTC epoch" to buildFrame(CMD_SYNC_TIME, payload)
            }
            else -> {
                val fmt = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss:SSS", java.util.Locale.US)
                fmt.timeZone = TimeZone.getDefault()
                "本地时间字符串" to buildFrame(CMD_QUERY_TIME, fmt.format(java.util.Date(now)).toByteArray(Charsets.UTF_8))
            }
        }
    }

    private fun pushAll() {
        if (!active) return
        val (label, frame) = frameForRound(round)
        round++
        val hex = frame.joinToString("") { "%02x".format(it) }
        for ((address, chars) in writable) {
            val gatt = gatts.firstOrNull { it.device?.address == address } ?: continue
            for (c in chars) {
                val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                c.value = frame
                val ok = runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        gatt.writeCharacteristic(c, frame, type) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(c)
                    }
                }.getOrElse { false }
                say("★ 第${round}轮推送[$label]到 ${gatt.device?.name ?: "?"} 特征 ${c.uuid}（$ok）：$hex")
            }
        }
    }

    fun stop() {
        if (!active) return
        active = false
        main.removeCallbacks(stopRunnable)
        main.removeCallbacks(timerRunnable)
        scanner?.let { s -> scanCallback?.let { s.stopScan(it) } }
        for (gatt in gatts) runCatching { gatt.close() }
        gatts.clear(); writable.clear()
        say("EC-BTP 时间推送结束")
    }

    private fun say(message: String) {
        Log.i(TAG, message)
        log("EC-BTP 推送：$message")
    }
}

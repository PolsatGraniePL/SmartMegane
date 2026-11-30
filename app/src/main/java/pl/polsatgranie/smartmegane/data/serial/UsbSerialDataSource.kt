package pl.polsatgranie.smartmegane.data.serial

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class UsbSerialDataSource(
    private val context: Context,
    private val baudRate: Int = 2_000_000,
    private val onBytesRead: (UsbConnectionState.Connected, ByteArray, Int, Long) -> Unit,
) {
    private companion object {
        private const val TAG = "SmartMeganeUsb"
        private const val NANOS_PER_MILLISECOND = 1_000_000L
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var readJob: Job? = null
    private var port: UsbSerialPort? = null
    private var connection: UsbDeviceConnection? = null
    private var connectedDeviceId: Int? = null
    private var deviceReceiver: BroadcastReceiver? = null

    private val _connectionState = MutableStateFlow<UsbConnectionState>(UsbConnectionState.Disconnected)
    val connectionState: StateFlow<UsbConnectionState> = _connectionState.asStateFlow()

    private val _devices = MutableStateFlow<List<UsbDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbDeviceInfo>> = _devices.asStateFlow()

    fun startMonitoring() {
        if (deviceReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action ?: return
                val device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                refreshDevices()
                if (action == UsbManager.ACTION_USB_DEVICE_DETACHED && device?.deviceId == connectedDeviceId) {
                    Log.w(TAG, "Connected device detached; disconnecting")
                    disconnect()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        deviceReceiver = receiver
    }

    fun stopMonitoring() {
        val receiver = deviceReceiver ?: return
        runCatching { context.unregisterReceiver(receiver) }
        deviceReceiver = null
    }

    fun refreshDevices() {
        val deviceList = usbManager.deviceList.values.toList()
        val infos = deviceList.map { device ->
            val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
            UsbDeviceInfo(
                deviceId = device.deviceId,
                deviceName = device.deviceName,
                vendorId = device.vendorId,
                productId = device.productId,
                hasDriver = driver != null,
                portCount = driver?.ports?.size ?: 0,
            )
        }.sortedBy { it.deviceName }
        _devices.value = infos
    }

    suspend fun connectFirstAvailable() {
        disconnect()
        _connectionState.value = UsbConnectionState.Searching
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (drivers.isEmpty()) {
            _connectionState.value = UsbConnectionState.NoDevice
            return
        }
        connectDevice(drivers.first().device, 0)
    }

    suspend fun connect(deviceId: Int, portIndex: Int = 0) {
        disconnect()
        _connectionState.value = UsbConnectionState.Searching
        val device = usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }
        if (device == null) {
            _connectionState.value = UsbConnectionState.Error("Device not found")
            Log.w(TAG, "Connect failed: deviceId=$deviceId not found")
            return
        }
        connectDevice(device, portIndex)
    }

    @Synchronized
    fun disconnect() {
        cleanup()
        _connectionState.value = UsbConnectionState.Disconnected
    }

    @Synchronized
    fun close() {
        cleanup()
        stopMonitoring()
        ioScope.cancel()
    }

    private fun startReading(port: UsbSerialPort, session: UsbConnectionState.Connected) {
        readJob?.cancel()
        readJob = ioScope.launch {
            val buffer = ByteArray(256)
            while (isActive) {
                val len = try {
                    port.read(buffer, 1000)
                } catch (e: Exception) {
                    if (isActive) handleReadFailure(session, e)
                    break
                }
                if (len > 0 && isActive) {
                    val timestampMs = System.nanoTime() / NANOS_PER_MILLISECOND
                    onBytesRead(session, buffer, len, timestampMs)
                }
            }
        }
    }

    @Synchronized
    private fun handleReadFailure(session: UsbConnectionState.Connected, error: Exception) {
        if (_connectionState.value !== session) return
        cleanup()
        _connectionState.value = UsbConnectionState.Error(error.message ?: "USB read failed")
        Log.e(TAG, "USB read failed", error)
    }

    private fun cleanup() {
        readJob?.cancel()
        readJob = null
        runCatching { port?.close() }
        runCatching { connection?.close() }
        port = null
        connection = null
        connectedDeviceId = null
    }

    private suspend fun connectDevice(device: UsbDevice, portIndex: Int) {
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
        if (driver == null) {
            _connectionState.value = UsbConnectionState.Error("No driver for device")
            Log.w(TAG, "No driver for device ${device.deviceName}")
            return
        }
        if (!usbManager.hasPermission(device)) {
            _connectionState.value = UsbConnectionState.PermissionRequired(device.deviceName)
            val granted = withTimeoutOrNull(15_000L) {
                requestPermission(device)
            } == true
            if (!granted || !usbManager.hasPermission(device)) {
                _connectionState.value = UsbConnectionState.PermissionDenied(device.deviceName)
                Log.w(TAG, "USB permission denied for ${device.deviceName}")
                return
            }
            _connectionState.value = UsbConnectionState.Searching
        }
        val connection = usbManager.openDevice(device)
        if (connection == null) {
            _connectionState.value = UsbConnectionState.Error("Unable to open USB device")
            Log.w(TAG, "Unable to open USB device ${device.deviceName}")
            return
        }
        val port = driver.ports.getOrNull(portIndex)
        if (port == null) {
            connection.close()
            _connectionState.value = UsbConnectionState.Error("No serial port available")
            Log.w(TAG, "No serial port available on ${device.deviceName}")
            return
        }
        port.open(connection)
        port.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        synchronized(this) {
            this.connection = connection
            this.port = port
            this.connectedDeviceId = device.deviceId
            val session = UsbConnectionState.Connected(device.deviceName)
            _connectionState.value = session
            Log.i(TAG, "Connected to ${device.deviceName} baud=$baudRate portIndex=$portIndex")
            startReading(port, session)
        }
    }

    private suspend fun requestPermission(device: UsbDevice): Boolean =
        suspendCancellableCoroutine { cont ->
            val action = "${context.packageName}.USB_PERMISSION"
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != action) return
                    val resultDevice =
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (resultDevice?.deviceId != device.deviceId) return
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    runCatching { context.unregisterReceiver(this) }
                    if (cont.isActive) cont.resume(granted)
                }
            }
            val filter = IntentFilter(action)
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                // UsbManager sends the PendingIntent result from the Android
                // system process. With targetSdk 35 a NOT_EXPORTED receiver can
                // miss that callback even though the permission was granted.
                ContextCompat.RECEIVER_EXPORTED,
            )
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                device.deviceId,
                Intent(action).setPackage(context.packageName),
                // UsbManager adds EXTRA_DEVICE and EXTRA_PERMISSION_GRANTED to
                // this PendingIntent. An immutable PendingIntent prevents those
                // system extras from reaching the receiver on recent Android.
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usbManager.requestPermission(device, pendingIntent)
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
        }
}

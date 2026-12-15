package de.jamdevlab.noduslux.core

/** Bluetooth SIG assigned numbers the app can name; anything else is shown as its number or UUID. */
object BleNames {
    private val COMPANIES = mapOf(
        0x0000 to "Ericsson", 0x0001 to "Nokia", 0x0002 to "Intel", 0x0003 to "IBM", 0x0004 to "Toshiba",
        0x0005 to "3Com", 0x0006 to "Microsoft", 0x0007 to "Lucent", 0x0008 to "Motorola", 0x000A to "Qualcomm (CSR)",
        0x000D to "Texas Instruments", 0x000F to "Broadcom", 0x001D to "Qualcomm", 0x0025 to "NXP", 0x0030 to "STMicroelectronics",
        0x0046 to "MediaTek", 0x004C to "Apple", 0x0057 to "Harman", 0x0059 to "Nordic", 0x005D to "Realtek",
        0x006B to "Polar", 0x0075 to "Samsung", 0x0087 to "Garmin", 0x009E to "Bose", 0x009F to "Suunto",
        0x00C4 to "LG", 0x00CD to "Microchip", 0x00D2 to "Dialog", 0x00E0 to "Google", 0x0101 to "Fitbit",
        0x0131 to "Cypress", 0x012D to "Sony", 0x0157 to "Huami", 0x0171 to "Amazon", 0x01DA to "Logitech",
        0x027D to "Huawei", 0x02E5 to "Espressif", 0x02FF to "Silicon Labs", 0x0310 to "SGL Italia", 0x038F to "Xiaomi",
        0x0499 to "Ruuvi", 0x0553 to "Nintendo", 0x05A7 to "Sonos", 0x067C to "Tile", 0x0822 to "Adafruit",
    )

    fun company(id: Int): String? = COMPANIES[id]

    private val SERVICES = mapOf(
        0x1800 to "Generic Access", 0x1801 to "Generic Attribute", 0x1802 to "Immediate Alert", 0x1803 to "Link Loss",
        0x1804 to "Tx Power", 0x1805 to "Current Time", 0x1808 to "Glucose", 0x1809 to "Health Thermometer",
        0x180A to "Device Information", 0x180D to "Heart Rate", 0x180F to "Battery", 0x1810 to "Blood Pressure",
        0x1812 to "Human Interface Device", 0x1813 to "Scan Parameters", 0x1814 to "Running Speed and Cadence",
        0x1816 to "Cycling Speed and Cadence", 0x1818 to "Cycling Power", 0x181A to "Environmental Sensing",
        0x181B to "Body Composition", 0x181C to "User Data", 0x181D to "Weight Scale", 0x181F to "Continuous Glucose Monitoring",
        0x1822 to "Pulse Oximeter", 0x1826 to "Fitness Machine", 0x1827 to "Mesh Provisioning", 0x1828 to "Mesh Proxy",
        0xFD6F to "Exposure Notification", 0xFE59 to "Nordic Secure DFU", 0xFEAA to "Eddystone",
    )

    private val VENDOR_SERVICES = mapOf("6e400001-b5a3-f393-e0a9-e50e24dcca9e" to "Nordic UART")

    private val CHARACTERISTICS = mapOf(
        0x2A00 to "Device Name", 0x2A01 to "Appearance", 0x2A02 to "Peripheral Privacy Flag", 0x2A04 to "Preferred Connection Parameters",
        0x2A05 to "Service Changed", 0x2A06 to "Alert Level", 0x2A07 to "Tx Power Level", 0x2A08 to "Date Time",
        0x2A19 to "Battery Level", 0x2A1C to "Temperature Measurement", 0x2A23 to "System ID", 0x2A24 to "Model Number",
        0x2A25 to "Serial Number", 0x2A26 to "Firmware Revision", 0x2A27 to "Hardware Revision", 0x2A28 to "Software Revision",
        0x2A29 to "Manufacturer Name", 0x2A2B to "Current Time", 0x2A35 to "Blood Pressure Measurement", 0x2A37 to "Heart Rate Measurement",
        0x2A38 to "Body Sensor Location", 0x2A39 to "Heart Rate Control Point", 0x2A4A to "HID Information", 0x2A4B to "Report Map",
        0x2A4C to "HID Control Point", 0x2A4D to "Report", 0x2A4E to "Protocol Mode", 0x2A50 to "PnP ID",
        0x2A6D to "Pressure", 0x2A6E to "Temperature", 0x2A6F to "Humidity",
    )

    private val VENDOR_CHARACTERISTICS = mapOf(
        "6e400002-b5a3-f393-e0a9-e50e24dcca9e" to "UART RX (write)",
        "6e400003-b5a3-f393-e0a9-e50e24dcca9e" to "UART TX (notify)",
    )

    private val DESCRIPTORS = mapOf(
        0x2900 to "Extended Properties", 0x2901 to "User Description", 0x2902 to "Client Configuration (CCCD)",
        0x2903 to "Server Configuration", 0x2904 to "Presentation Format", 0x2906 to "Valid Range", 0x2908 to "Report Reference",
    )

    /** GAP appearance categories (value shr 6). */
    private val APPEARANCES = mapOf(
        1 to "Phone", 2 to "Computer", 3 to "Watch", 4 to "Clock", 5 to "Display", 6 to "Remote control", 7 to "Glasses",
        8 to "Tag", 9 to "Keyring", 10 to "Media player", 11 to "Barcode scanner", 12 to "Thermometer", 13 to "Heart rate sensor",
        14 to "Blood pressure", 15 to "Input device", 16 to "Glucose meter", 17 to "Running sensor", 18 to "Cycling sensor",
        49 to "Pulse oximeter", 50 to "Weight scale", 51 to "Personal mobility", 52 to "Glucose monitor", 53 to "Insulin pump",
        54 to "Medication delivery", 81 to "Outdoor sports",
    )

    private const val BASE = "-0000-1000-8000-00805f9b34fb"

    /** The 16-bit number of a Bluetooth base UUID ("0000180f-0000-1000-8000-00805f9b34fb" gives 0x180F), else null. */
    fun short(uuid: String): Int? {
        val u = uuid.lowercase()
        return if (u.length == 36 && u.startsWith("0000") && u.endsWith(BASE)) u.substring(4, 8).toIntOrNull(16) else null
    }

    /** "180F" for base UUIDs, the full lowercase UUID otherwise. */
    fun shortText(uuid: String): String = short(uuid)?.let { "%04X".format(it) } ?: uuid.lowercase()

    fun service(uuid: String): String? = short(uuid)?.let { SERVICES[it] } ?: VENDOR_SERVICES[uuid.lowercase()]
    fun characteristic(uuid: String): String? = short(uuid)?.let { CHARACTERISTICS[it] } ?: VENDOR_CHARACTERISTICS[uuid.lowercase()]
    fun descriptor(uuid: String): String? = short(uuid)?.let { DESCRIPTORS[it] }
    fun appearance(value: Int): String? = APPEARANCES[value shr 6]
}

// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A pretend Garmin watch on the other end of the Bluetooth link, written from the protocol notes rather than from the
 * phone's code: it hands out a GFDI handle, introduces itself, serves its directory and files in chunks and waits for
 * each acknowledgement. It runs on its own thread, like a real Bluetooth callback thread.
 *
 * Knobs make it misbehave the way a real link can.
 */
class FakeGarminWatch(
    val files: Map<Int, Pair<GarminFileType, ByteArray>>,
    private val reliable: Boolean = true,
    /** Refuse a reliable (MLR) registration, as older firmware might. */
    private val refuseReliable: Boolean = false,
    private val chunkSize: Int = 100,
    private val deviceName: String = "fenix 8",
    /** Every n-th file chunk goes out with a wrong checksum (0: never). */
    private val damageEvery: Int = 0,
    /** Stop sending after this many chunks (simulates a watch that goes quiet). */
    private val goQuietAfterChunks: Int = Int.MAX_VALUE,
    /** Send these extra messages right after DEVICE_INFORMATION, to see how the phone answers. */
    private val extraAfterHello: List<GfdiMessage> = emptyList(),
    private val fileDates: Map<Int, Long> = emptyMap(),
    /** Subscribe to phone notifications as soon as the introductions are done, and ask for details of every one announced. */
    private val notifications: Boolean = false,
    /**
     * After this many notification updates the watch's message layer gets stuck, as a fenix 8 was seen to do: the link
     * still acknowledges every packet, but no message gets an answer and the watch sends nothing of its own.
     */
    private val stuckAfterUpdates: Int = Int.MAX_VALUE,
    /** The largest GFDI message the watch says it takes, in its introduction. */
    private val maxPacketSize: Int = 4096,
    /** v1.54.0: what the watch says to a new file (the order of GarminUpload.CreateStatus; 0 is OK) and to the upload request (UploadStatus). */
    private val createStatus: Int = 0,
    private val uploadStatus: Int = 0,
    /** The watch stops the upload (TransferStatus ABORT) when this many pieces are in (0: never). */
    private val abortUploadAfterPieces: Int = 0,
    /** The watch says nothing at all to a new file, as a watch that is busy elsewhere would. */
    private val ignoreNewFiles: Boolean = false,
    /** The watch wants the upload to start here instead of at the start (a thing it should not do). */
    private val uploadStartOffset: Int = 0,
    /** v1.57.0: the watch says no (status 2) to the real-time steps service, as a model without it would. */
    private val refuseSteps: Boolean = false,
    /** v1.58.0: the real-time services (see GarminLiveStats.SERVICES) this watch says no to, as a model without them would. */
    private val refuseStats: Set<Int> = emptySet(),
) {
    lateinit var phone: GarminBleSession
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "fake-watch").apply { isDaemon = true } }
    private val scheduler = ExecutorScheduler()

    /** Every GFDI message the phone sent, in order. */
    val fromPhone = CopyOnWriteArrayList<GfdiMessage>()
    val managementFromPhone = CopyOnWriteArrayList<ByteArray>()
    val archived = CopyOnWriteArrayList<Int>()

    /** What the watch learned from each notification update: type, flags, category, count, id, phone flags. */
    val updates = CopyOnWriteArrayList<IntArray>()

    /** What the watch shows for each notification once it has asked for details: attribute code to bytes. */
    val shown = java.util.concurrent.ConcurrentHashMap<Int, Map<Int, ByteArray>>()

    /** How many complete answers about a notification the watch has received. */
    val answersReceived = java.util.concurrent.atomic.AtomicInteger()

    /** v1.51.0: the FIT definition and data messages the phone sent (their payloads), and which protobuf answers arrived whole. */
    val fitDefinitions = CopyOnWriteArrayList<ByteArray>()
    val fitData = CopyOnWriteArrayList<ByteArray>()
    val protobufAnswers = java.util.concurrent.ConcurrentHashMap<Int, ByteArray>()

    /** v1.54.0: the files the phone put on the watch whole: kind (data type, sub type) and bytes; the pieces seen so far. */
    val uploaded = CopyOnWriteArrayList<Pair<IntArray, ByteArray>>()
    val uploadPieces = java.util.concurrent.atomic.AtomicInteger()
    private var receiving: java.io.ByteArrayOutputStream? = null
    private var receivingSize = 0
    private var receivingKind = intArrayOf(0, 0)
    private var receivingCrc = 0

    /** v1.53.0: every protobuf question the phone asked that is not the battery one, as the phone sent it. */
    val protobufQuestions = CopyOnWriteArrayList<GarminProtobuf.Chunk>()

    /** For every piece of a protobuf answer: its offset, the whole length and the piece's length. */
    val answerPieces = CopyOnWriteArrayList<IntArray>()
    private val answerBuffers = HashMap<Int, java.io.ByteArrayOutputStream>()

    /** The names of apps the watch asked for, package to name. */
    val appNames = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The charge the fake watch reports when the phone asks; the test can change it before a refresh. */
    @Volatile var batteryLevel: Int = 80

    /** The payload of the phone's answer to the watch's last notification subscription. */
    @Volatile var subscriptionReply: ByteArray? = null
    private val details = java.io.ByteArrayOutputStream()
    private var detailsTotal = 0
    private var detailsCrc = 0

    private var handle = 0
    private var heartRateHandle = 0

    /** v1.57.0: the handle the watch gave its real-time steps service (0: none yet) and how many times the phone registered it. */
    @Volatile var stepsHandle = 0
        private set
    val stepsRegistrations = java.util.concurrent.atomic.AtomicInteger()

    /** v1.58.0: the handle the watch gave each calories, floors, Body Battery and breathing service (service to handle), and how often each was registered. */
    val statHandles = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    val statRegistrations = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.atomic.AtomicInteger>()

    /** A fenix 8 ignores service registrations before it has sent its configuration. */
    private val configurationSent = AtomicBoolean(false)
    var heartRateSubscribed = false
        private set
    var heartRateLevel = 80
    var heartRateResting = 55
    private var mlr: MlrChannel? = null
    private val cobs = CobsStream()
    private var serving: ByteArray? = null
    private var crc = 0
    private var chunksSent = 0

    /** The phone's pipe: a Bluetooth write arriving at the watch. */
    val pipe = GarminBlePipe { packet -> thread.execute { receive(packet) } }

    fun shutdown() {
        thread.shutdownNow()
        scheduler.shutdown()
    }

    /** The watch asks the phone to send (or stop sending) notifications. */
    fun subscribeToNotifications(on: Boolean = true) =
        thread.execute { send(GfdiMessage(GfdiType.NOTIFICATION_SUBSCRIPTION, byteArrayOf(if (on) 1 else 0, 0))) }

    /** The person taps "dismiss" on the watch. */
    fun dismissOnWatch(id: Int) = thread.execute {
        send(GfdiMessage.build(GfdiType.NOTIFICATION_CONTROL) { byte(0x80); int(id); byte(98) })
    }

    /** The watch asks what an app is called. */
    fun askAppName(pkg: String) = thread.execute {
        send(GfdiMessage.build(GfdiType.NOTIFICATION_CONTROL) { byte(1); bytes(pkg.toByteArray()); byte(0); byte(0) })
    }

    /** The watch sends one message of its own, such as *Find my phone* (v1.33.0). */
    fun say(message: GfdiMessage) = thread.execute { send(message) }

    /** Waits until everything queued so far has been handled. */
    fun drain() {
        repeat(3) { thread.submit {}.get(5, TimeUnit.SECONDS) }
    }

    private fun toPhone(packet: ByteArray) = phone.onNotification(packet)

    private fun receive(packet: ByteArray) {
        val first = packet[0].toInt() and 0xFF
        val channel = mlr
        when {
            channel != null && first and 0x80 != 0 -> channel.onPacket(packet)
            first == 0 -> management(packet)
            heartRateHandle != 0 && first == heartRateHandle -> {
                heartRateSubscribed = packet.size > 1 && packet[1].toInt() == 1
                if (heartRateSubscribed) sendHeartRate()
            }
            first == handle -> gfdiBytes(packet.copyOfRange(1, packet.size))
        }
    }

    private fun management(packet: ByteArray) {
        managementFromPhone += packet
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        buf.get()
        val type = buf.get().toInt()
        val client = buf.getLong()
        when (type) {
            5 -> toPhone(managementAnswer(6, client) { putShort(0) })
            0 -> {
                val service = buf.getShort().toInt()
                val wantsReliable = buf.get().toInt() == 2
                if (wantsReliable && refuseReliable) {
                    toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(1) })
                    return
                }
                if (service == MultiLink.SERVICE_REALTIME_STEPS) {
                    stepsRegistrations.incrementAndGet()
                    if (refuseSteps || !configurationSent.get()) {
                        toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(2) })
                        return
                    }
                    stepsHandle = 0x03
                    toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(0); put(stepsHandle.toByte()); put(0) })
                    return
                }
                if (service in GarminLiveStats.SERVICES) {
                    statRegistrations.getOrPut(service) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
                    if (service in refuseStats || !configurationSent.get()) {
                        toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(2) })
                        return
                    }
                    val granted = 0x04 + GarminLiveStats.SERVICES.indexOf(service)
                    statHandles[service] = granted
                    toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(0); put(granted.toByte()); put(0) })
                    return
                }
                if (service == MultiLink.SERVICE_REALTIME_HR) {
                    if (!configurationSent.get()) {
                        toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(1) })
                        return
                    }
                    heartRateHandle = 0x02
                    toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(0); put(heartRateHandle.toByte()); put(0) })
                    return
                }
                val useReliable = wantsReliable && reliable
                handle = if (useReliable) 0x81 else 0x01
                mlr = if (useReliable) MlrChannel(handle, 20, ::toPhone, ::gfdiBytes, scheduler) else null
                toPhone(managementAnswer(1, client) { putShort(service.toShort()); put(0); put(handle.toByte()); put(if (useReliable) 1 else 0) })
                hello()
            }
        }
    }

    private fun managementAnswer(type: Int, client: Long, body: ByteBuffer.() -> Unit): ByteArray {
        val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0)
        buf.put(type.toByte())
        buf.putLong(client)
        buf.body()
        return buf.array().copyOf(buf.position())
    }

    /** One real-time steps packet, as the watch sends it on its service handle: the steps so far today and the day's goal. */
    fun sendSteps(steps: Long, goal: Long = 10_000) {
        val routing = stepsHandle
        if (routing == 0) return
        val buf = ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(routing.toByte()).putInt(steps.toInt()).putInt(goal.toInt())
        toPhone(buf.array())
    }

    /** Whatever bytes after the steps handle, for a packet the phone cannot read. */
    fun sendStepsRaw(payload: ByteArray) {
        val routing = stepsHandle
        if (routing == 0) return
        toPhone(byteArrayOf(routing.toByte()) + payload)
    }

    /** The bytes the watch sends on the handle of one of the calories, floors, Body Battery or breathing services (nothing if it has none). */
    fun sendStat(service: Int, payload: ByteArray) {
        val routing = statHandles[service] ?: return
        toPhone(byteArrayOf(routing.toByte()) + payload)
    }

    /** The watch closes the handle of one of those services (the answer it gives to a close request), as it does when it stops a service by itself. */
    fun closeStat(service: Int) {
        val routing = statHandles[service] ?: return
        toPhone(managementAnswer(3, MultiLink.CLIENT_ID) { putShort(service.toShort()); put(routing.toByte()) })
    }

    /** One real-time heart-rate sample, as the watch sends it on its service handle. */
    fun sendHeartRate(bpm: Int = heartRateLevel, resting: Int = heartRateResting) {
        val routing = heartRateHandle
        if (routing == 0) return
        toPhone(byteArrayOf(routing.toByte(), 0, bpm.toByte(), resting.toByte()))
    }

    private fun send(message: GfdiMessage) {
        val wire = Cobs.encode(message.encode())
        val channel = mlr
        if (channel != null) {
            channel.send(wire)
        } else {
            wire.toList().chunked(19).forEach { toPhone(byteArrayOf(handle.toByte()) + it.toByteArray()) }
        }
    }

    private fun hello() {
        send(
            GfdiMessage.build(GfdiType.DEVICE_INFORMATION) {
                short(150); short(4536); int(123456789); short(2119); short(maxPacketSize)
                string(deviceName); string(deviceName); string("47mm")
                byte(0); byte(0)
            },
        )
        extraAfterHello.forEach(::send)
    }

    /** True once the message layer is stuck (see [stuckAfterUpdates]). */
    @Volatile var stuck = false
        private set

    private fun gfdiBytes(bytes: ByteArray) {
        for (frame in cobs.feed(bytes)) {
            val message = GfdiMessage.parse(frame)
            fromPhone += message
            if (!stuck && message.type == GfdiType.NOTIFICATION_UPDATE && updates.size >= stuckAfterUpdates) stuck = true
            if (stuck) continue
            onMessage(message)
        }
    }

    private fun onMessage(message: GfdiMessage) {
        val r = message.reader()
        when (message.type) {
            GfdiType.RESPONSE -> {
                val original = r.short()
                when {
                    // the phone's full answer to our introduction (the plain ACK is 3 bytes)
                    original == GfdiType.DEVICE_INFORMATION && message.payload.size > 3 -> {
                        configurationSent.set(true)
                        send(GfdiMessage.build(GfdiType.CONFIGURATION) { byte(2); byte(0xFF); byte(0x01) })
                    }
                    original == GfdiType.FILE_TRANSFER_DATA -> {
                        r.byte()
                        val status = r.byte()
                        val next = r.int()
                        if (status == 0) sendChunk(next)
                    }
                    original == GfdiType.NOTIFICATION_SUBSCRIPTION -> subscriptionReply = message.payload
                }
            }
            GfdiType.CONFIGURATION -> if (notifications) send(GfdiMessage(GfdiType.NOTIFICATION_SUBSCRIPTION, byteArrayOf(1, 0)))
            GfdiType.PROTOBUF_REQUEST -> onProtobufRequest(message)
            GfdiType.PROTOBUF_RESPONSE -> onProtobufAnswer(message)
            GfdiType.FIT_DEFINITION -> {
                fitDefinitions += message.payload
                send(GfdiMessage.response(GfdiType.FIT_DEFINITION) { byte(0) }) // applied
            }
            GfdiType.FIT_DATA -> {
                fitData += message.payload
                send(GfdiMessage.response(GfdiType.FIT_DATA) { byte(0) }) // applied
            }
            GfdiType.NOTIFICATION_UPDATE -> onNotificationUpdate(message.payload)
            GfdiType.NOTIFICATION_DATA -> onNotificationData(message)
            GfdiType.DOWNLOAD_REQUEST -> {
                val index = r.short()
                val bytes = if (index == 0) directory() else files[index]?.second
                if (bytes == null) {
                    send(GfdiMessage.response(GfdiType.DOWNLOAD_REQUEST) { byte(1); int(0) }) // index not found
                    return
                }
                serving = bytes
                crc = 0
                send(GfdiMessage.response(GfdiType.DOWNLOAD_REQUEST) { byte(0); int(bytes.size) })
                sendChunk(0)
            }
            GfdiType.SET_FILE_FLAG -> {
                archived += r.short()
                send(GfdiMessage.response(GfdiType.SET_FILE_FLAG))
            }
            GfdiType.CREATE_FILE -> {
                if (ignoreNewFiles) return
                receivingSize = r.int()
                receivingKind = intArrayOf(r.byte(), r.byte())
                send(
                    GfdiMessage.response(GfdiType.CREATE_FILE) {
                        byte(createStatus)
                        short(7) // the slot the watch made
                        byte(receivingKind[0])
                        byte(receivingKind[1])
                        short(1)
                    },
                )
            }
            GfdiType.UPLOAD_REQUEST -> {
                r.short() // the slot
                r.int() // size
                r.int() // offset
                r.short() // crc seed
                receiving = java.io.ByteArrayOutputStream()
                receivingCrc = 0
                uploadPieces.set(0)
                send(
                    GfdiMessage.response(GfdiType.UPLOAD_REQUEST) {
                        byte(uploadStatus)
                        int(uploadStartOffset)
                        int(receivingSize)
                        short(0)
                    },
                )
            }
            GfdiType.FILE_TRANSFER_DATA -> onUploadedPiece(r)
        }
    }

    /** A piece of a file the phone is putting on the watch: check the offset and the running checksum, keep it, ask for the next. */
    private fun onUploadedPiece(r: GfdiReader) {
        val buffer = receiving ?: return
        r.byte() // flags
        val crc = r.short()
        val offset = r.int()
        val piece = r.rest()
        val pieces = uploadPieces.incrementAndGet()
        if (abortUploadAfterPieces in 1..pieces) {
            send(GfdiMessage.response(GfdiType.FILE_TRANSFER_DATA) { byte(2); int(offset) }) // ABORT
            receiving = null
            return
        }
        val expected = GarminCrc.compute(piece, seed = receivingCrc)
        if (offset != buffer.size()) {
            send(GfdiMessage.response(GfdiType.FILE_TRANSFER_DATA) { byte(4); int(buffer.size()) }) // OFFSET_MISMATCH
            return
        }
        if (expected != crc) {
            send(GfdiMessage.response(GfdiType.FILE_TRANSFER_DATA) { byte(3); int(buffer.size()) }) // CRC_MISMATCH
            return
        }
        receivingCrc = crc
        buffer.write(piece)
        if (buffer.size() >= receivingSize) uploaded += receivingKind to buffer.toByteArray()
        send(GfdiMessage.response(GfdiType.FILE_TRANSFER_DATA) { byte(0); int(buffer.size()) })
    }

    /** Sends a charge the phone did not ask for, as a Fenix 8 does after "enable battery updates". */
    fun reportBattery(level: Int, requestId: Int = 0xBEEF) = thread.execute {
        send(GarminProtobuf.response(requestId and 0xFFFF, batterySmart(level)))
    }

    /** Answers the battery question; other protobuf questions are left to the test that sent them. */
    private fun onProtobufRequest(message: GfdiMessage) {
        val chunk = runCatching { GarminProtobuf.parse(message) }.getOrNull() ?: return
        if (!chunk.data.contentEquals(GarminProtobuf.BATTERY_QUESTION)) {
            protobufQuestions += chunk
            return
        }
        send(GarminProtobuf.response(chunk.requestId, batterySmart(batteryLevel)))
    }

    /** A piece of a protobuf answer from the phone: confirm it as kept, and keep the whole when the last piece is in. */
    private fun onProtobufAnswer(message: GfdiMessage) {
        val chunk = runCatching { GarminProtobuf.parse(message) }.getOrNull() ?: return
        answerPieces += intArrayOf(chunk.offset, chunk.total, chunk.data.size)
        send(
            GfdiMessage.response(GfdiType.PROTOBUF_RESPONSE) {
                short(chunk.requestId); int(chunk.offset); byte(GarminProtobuf.CHUNK_KEPT); byte(GarminProtobuf.NO_ERROR)
            },
        )
        val buffer = answerBuffers.getOrPut(chunk.requestId) { java.io.ByteArrayOutputStream() }
        if (chunk.offset == 0) buffer.reset()
        if (chunk.offset == buffer.size()) buffer.write(chunk.data)
        if (buffer.size() >= chunk.total) {
            protobufAnswers[chunk.requestId] = buffer.toByteArray()
            answerBuffers.remove(chunk.requestId)
        }
    }

    /** Smart.device_status_service { remote_device_battery_status_response { battery_level: N } } */
    private fun batterySmart(level: Int): ByteArray =
        byteArrayOf(0x42, 0x04, 0x1A, 0x02, 0x10, level.coerceIn(0, 100).toByte())

    /** The phone announced a notification: note it, acknowledge it and (like a real watch) ask what it says. */
    private fun onNotificationUpdate(payload: ByteArray) {
        val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val type = b.get().toInt() and 0xFF
        val flags = b.get().toInt() and 0xFF
        val category = b.get().toInt() and 0xFF
        val count = b.get().toInt() and 0xFF
        val id = b.getInt()
        val phoneFlags = b.get().toInt() and 0xFF
        updates += intArrayOf(type, flags, category, count, id, phoneFlags)
        send(GfdiMessage.response(GfdiType.NOTIFICATION_UPDATE))
        if (type == 2) {
            shown.remove(id)
            return
        }
        // APP_IDENTIFIER, TITLE (64), MESSAGE (500), MESSAGE_SIZE, DATE and ACTIONS (32, plus the extra byte)
        send(
            GfdiMessage.build(GfdiType.NOTIFICATION_CONTROL) {
                byte(0); int(id)
                byte(0); byte(1); short(64); byte(3); short(500); byte(4); byte(5); byte(127); short(32); byte(1)
            },
        )
    }

    /** A chunk of an answer: check the offset and the running checksum, acknowledge, and read the answer when it is whole. */
    private fun onNotificationData(message: GfdiMessage) {
        val r = message.reader()
        val total = r.short()
        val crc = r.short()
        val offset = r.short()
        val chunk = r.rest()
        if (offset == 0) {
            details.reset()
            detailsTotal = total
            detailsCrc = 0
        }
        detailsCrc = GarminCrc.compute(chunk, seed = detailsCrc)
        if (detailsCrc != crc || offset != details.size()) {
            send(GfdiMessage.response(GfdiType.NOTIFICATION_DATA) { byte(3) }) // checksum mismatch
            return
        }
        details.write(chunk)
        send(GfdiMessage.response(GfdiType.NOTIFICATION_DATA) { byte(0) })
        if (details.size() == detailsTotal) readAnswer(details.toByteArray())
    }

    private fun readAnswer(bytes: ByteArray) {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        when (b.get().toInt()) {
            0 -> {
                val id = b.getInt()
                val attributes = LinkedHashMap<Int, ByteArray>()
                while (b.hasRemaining()) {
                    val code = b.get().toInt() and 0xFF
                    val value = ByteArray(b.getShort().toInt() and 0xFFFF).also { b.get(it) }
                    attributes[code] = value
                }
                shown[id] = attributes
                answersReceived.incrementAndGet()
            }
            1 -> {
                val pkg = StringBuilder()
                while (true) {
                    val c = b.get().toInt()
                    if (c == 0) break
                    pkg.append(c.toChar())
                }
                b.get() // attribute 0: the name
                val name = ByteArray(b.getShort().toInt() and 0xFFFF).also { b.get(it) }
                appNames[pkg.toString()] = String(name)
            }
        }
    }

    private fun sendChunk(offset: Int) {
        val data = serving ?: return
        if (offset >= data.size) {
            serving = null
            return
        }
        if (chunksSent >= goQuietAfterChunks) return
        chunksSent++
        val chunk = data.copyOfRange(offset, minOf(data.size, offset + chunkSize))
        crc = GarminCrc.compute(chunk, seed = crc)
        val damaged = damageEvery > 0 && chunksSent % damageEvery == 0
        send(
            GfdiMessage.build(GfdiType.FILE_TRANSFER_DATA) {
                byte(0)
                short(if (damaged) crc xor 0x5A5A else crc)
                int(offset)
                bytes(chunk)
            },
        )
    }

    private fun directory(): ByteArray = GfdiWriter().apply {
        for ((index, file) in files.toSortedMap()) {
            short(index); byte(file.first.dataType); byte(file.first.subType); short(index); byte(0); byte(0)
            int(file.second.size); int((fileDates[index] ?: 1_100_000_000L).toInt())
        }
    }.toByteArray()
}

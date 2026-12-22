package online.libang.glyph.bootstrap.bukkit.minimap.nms

import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.UnsafeValues
import org.bukkit.World
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Optional
import java.util.UUID

/**
 * Reflection bridge to the Mojang-mapped Paper/Leaf 26.x runtime. Only this file names server internals;
 * everything is resolved once in [init] so a missing member fails at startup, not mid-game.
 * Packets are opaque [Any] values outside this file.
 */
object Nms {
    private val lookup = MethodHandles.lookup()

    private lateinit var entityId: MethodHandle
    private lateinit var getHandle: MethodHandle
    private lateinit var playerConnection: Field
    private lateinit var listenerSend: Method
    private lateinit var listenerConnection: Field
    private lateinit var connectionChannel: Field

    private lateinit var addEntity: MethodHandle
    private lateinit var setEntityData: MethodHandle
    private lateinit var dataValueCreate: Method
    private lateinit var mapItemData: MethodHandle
    private lateinit var mapPatch: MethodHandle
    private lateinit var mapIdCtor: MethodHandle
    private lateinit var removeEntities: MethodHandle
    private lateinit var passengersCodec: Any
    private lateinit var decode: Method
    private lateinit var friendlyBuf: MethodHandle
    private lateinit var writeVarInt: Method
    private lateinit var writeVarIntArray: Method
    private lateinit var passengersClass: Class<*>
    private lateinit var bundleCtor: MethodHandle
    private lateinit var bundleClass: Class<*>
    private lateinit var bundleParts: Method
    private lateinit var mapColorById: Method
    private lateinit var colorFromPacked: Method
    private lateinit var passengersVehicle: Method
    private lateinit var passengersList: Method
    private lateinit var asVanilla: Method
    private lateinit var vector3f: MethodHandle
    private lateinit var itemStackCtor: MethodHandle
    private lateinit var itemStackSet: Method
    private lateinit var filledMap: Any
    private lateinit var mapIdComponent: Any
    private lateinit var itemFrameType: Any
    private lateinit var textDisplayType: Any
    private lateinit var vec3Zero: Any
    private lateinit var directionUp: Any
    private lateinit var directionDown: Any
    private lateinit var directionData: Method
    private lateinit var encodedSizeCodecField: (Class<*>) -> Any?
    private var registryAccess: Any? = null
    private lateinit var registryBuf: MethodHandle

    /** Entity data accessors by role; their numeric ids are recorded in [indices] for diagnostics. */
    lateinit var flags: Any; private set
    lateinit var hangingDirection: Any; private set
    lateinit var frameItem: Any; private set
    lateinit var displayScale: Any; private set
    lateinit var displayBillboard: Any; private set
    lateinit var displayBrightness: Any; private set
    lateinit var text: Any; private set
    lateinit var textLineWidth: Any; private set
    lateinit var textBackground: Any; private set
    lateinit var textStyle: Any; private set
    val indices = LinkedHashMap<String, Int>()

    /** Pipeline handler names (constants of net.minecraft.network.HandlerNames). */
    var encoderName = "encoder"; private set
    var unbundlerName = "unbundler"; private set

    /** Map colour base id by RGB of [org.bukkit.block.data.BlockData.getMapColor]. */
    val baseIdByRgb = HashMap<Int, Int>()
    var waterBaseId = 12; private set

    // Load without initializing: some server classes (e.g. Connection) read server config in <clinit>.
    private fun cls(name: String): Class<*> = Class.forName(name, false, Nms::class.java.classLoader)

    fun init() {
        val craftPlayer = cls("org.bukkit.craftbukkit.entity.CraftPlayer")
        getHandle = lookup.unreflect(craftPlayer.getMethod("getHandle"))
        val serverPlayer = cls("net.minecraft.server.level.ServerPlayer")
        playerConnection = serverPlayer.getField("connection")
        val common = cls("net.minecraft.server.network.ServerCommonPacketListenerImpl")
        val packetClass = cls("net.minecraft.network.protocol.Packet")
        listenerSend = common.getMethod("send", packetClass)
        listenerConnection = common.getField("connection")
        connectionChannel = cls("net.minecraft.network.Connection").getField("channel")

        val entityType = cls("net.minecraft.world.entity.EntityType")
        val vec3 = cls("net.minecraft.world.phys.Vec3")
        addEntity = lookup.unreflectConstructor(cls("net.minecraft.network.protocol.game.ClientboundAddEntityPacket").getConstructor(
            Int::class.java, UUID::class.java, Double::class.java, Double::class.java, Double::class.java,
            Float::class.java, Float::class.java, entityType, Int::class.java, vec3, Double::class.java))
        setEntityData = lookup.unreflectConstructor(cls("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket")
            .getConstructor(Int::class.java, List::class.java))
        val accessorClass = cls("net.minecraft.network.syncher.EntityDataAccessor")
        dataValueCreate = cls("net.minecraft.network.syncher.SynchedEntityData\$DataValue").getMethod("create", accessorClass, Any::class.java)
        val mapId = cls("net.minecraft.world.level.saveddata.maps.MapId")
        mapIdCtor = lookup.unreflectConstructor(mapId.getConstructor(Int::class.java))
        val patchClass = cls("net.minecraft.world.level.saveddata.maps.MapItemSavedData\$MapPatch")
        mapPatch = lookup.unreflectConstructor(patchClass.getConstructor(Int::class.java, Int::class.java, Int::class.java, Int::class.java, ByteArray::class.java))
        mapItemData = lookup.unreflectConstructor(cls("net.minecraft.network.protocol.game.ClientboundMapItemDataPacket")
            .getConstructor(mapId, Byte::class.java, Boolean::class.java, Optional::class.java, Optional::class.java))
        removeEntities = lookup.unreflectConstructor(cls("net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket").getConstructor(IntArray::class.java))

        passengersClass = cls("net.minecraft.network.protocol.game.ClientboundSetPassengersPacket")
        passengersCodec = passengersClass.getField("STREAM_CODEC").get(null)
        passengersVehicle = passengersClass.getMethod("getVehicle")
        passengersList = passengersClass.getMethod("getPassengers")
        decode = cls("net.minecraft.network.codec.StreamDecoder").getMethod("decode", Any::class.java)
        val fbb = cls("net.minecraft.network.FriendlyByteBuf")
        friendlyBuf = lookup.unreflectConstructor(fbb.getConstructor(io.netty.buffer.ByteBuf::class.java))
        writeVarInt = fbb.getMethod("writeVarInt", Int::class.java)
        writeVarIntArray = fbb.getMethod("writeVarIntArray", IntArray::class.java)

        val bundle = cls("net.minecraft.network.protocol.game.ClientboundBundlePacket")
        bundleCtor = lookup.unreflectConstructor(bundle.getConstructor(Iterable::class.java))
        bundleClass = cls("net.minecraft.network.protocol.BundlePacket")
        bundleParts = bundleClass.getMethod("subPackets")

        asVanilla = cls("io.papermc.paper.adventure.PaperAdventure").getMethod("asVanilla", Component::class.java)
        vector3f = lookup.unreflectConstructor(cls("org.joml.Vector3f").getConstructor(Float::class.java, Float::class.java, Float::class.java))
        val itemStack = cls("net.minecraft.world.item.ItemStack")
        itemStackCtor = lookup.unreflectConstructor(itemStack.getConstructor(cls("net.minecraft.world.level.ItemLike")))
        itemStackSet = itemStack.getMethod("set", cls("net.minecraft.core.component.DataComponentType"), Any::class.java)
        filledMap = cls("net.minecraft.world.item.Items").getField("FILLED_MAP").get(null)
        mapIdComponent = cls("net.minecraft.core.component.DataComponents").getField("MAP_ID").get(null)
        // 26.1 kept the constants on EntityType itself. Do not hide initialization or access errors.
        val types = try { cls("net.minecraft.world.entity.EntityTypes") } catch (_: ClassNotFoundException) { entityType }
        entityId = resolveEntityId(UnsafeValues::class.java)
        itemFrameType = types.getField("ITEM_FRAME").get(null)
        textDisplayType = types.getField("TEXT_DISPLAY").get(null)
        vec3Zero = vec3.getField("ZERO").get(null)
        val direction = cls("net.minecraft.core.Direction")
        directionUp = direction.getField("UP").get(null)
        directionDown = direction.getField("DOWN").get(null)
        directionData = direction.getMethod("get3DDataValue")

        val entity = cls("net.minecraft.world.entity.Entity")
        val hanging = cls("net.minecraft.world.entity.decoration.HangingEntity")
        val frame = cls("net.minecraft.world.entity.decoration.ItemFrame")
        val display = cls("net.minecraft.world.entity.Display")
        val textDisplay = cls("net.minecraft.world.entity.Display\$TextDisplay")
        flags = accessor(entity, "DATA_SHARED_FLAGS_ID")
        hangingDirection = accessor(hanging, "DATA_DIRECTION")
        frameItem = accessor(frame, "DATA_ITEM")
        displayScale = accessor(display, "DATA_SCALE_ID")
        displayBillboard = accessor(display, "DATA_BILLBOARD_RENDER_CONSTRAINTS_ID")
        displayBrightness = accessor(display, "DATA_BRIGHTNESS_OVERRIDE_ID")
        text = accessor(textDisplay, "DATA_TEXT_ID")
        textLineWidth = accessor(textDisplay, "DATA_LINE_WIDTH_ID")
        textBackground = accessor(textDisplay, "DATA_BACKGROUND_COLOR_ID")
        textStyle = accessor(textDisplay, "DATA_STYLE_FLAGS_ID")

        val names = cls("net.minecraft.network.HandlerNames")
        encoderName = names.getField("ENCODER").get(null) as String
        unbundlerName = names.getField("UNBUNDLER").get(null) as String

        val mapColor = cls("net.minecraft.world.level.material.MapColor")
        val byId = mapColor.getMethod("byId", Int::class.java)
        val colField = mapColor.getField("col")
        val idField = mapColor.getField("id")
        for (id in 1 until 64) {
            val c = runCatching { byId.invoke(null, id) }.getOrNull() ?: continue
            val rgb = colField.getInt(c)
            if (rgb != 0) baseIdByRgb.putIfAbsent(rgb, idField.getInt(c))
        }
        waterBaseId = idField.getInt(mapColor.getField("WATER").get(null))
        mapColorById = byId
        colorFromPacked = mapColor.getMethod("getColorFromPackedId", Int::class.java)

        val registryFriendly = cls("net.minecraft.network.RegistryFriendlyByteBuf")
        val registryAccessClass = cls("net.minecraft.core.RegistryAccess")
        registryBuf = lookup.unreflectConstructor(registryFriendly.getConstructor(io.netty.buffer.ByteBuf::class.java, registryAccessClass))
        val server = cls("net.minecraft.server.MinecraftServer")
        registryAccess = runCatching { server.getMethod("registryAccess").invoke(server.getMethod("getServer").invoke(null)) }.getOrNull()
        val encode = cls("net.minecraft.network.codec.StreamEncoder").getMethod("encode", Any::class.java, Any::class.java)
        encodedSizeCodecField = { c -> runCatching { c.getField("STREAM_CODEC").get(null) }.getOrNull() }
        encoder = encode
    }

    // 26.1 allocated from a global counter. Normalize both Paper signatures at startup.
    internal fun resolveEntityId(owner: Class<*>): MethodHandle {
        val method = try {
            owner.getMethod("nextEntityId", World::class.java)
        } catch (_: NoSuchMethodException) {
            owner.getMethod("nextEntityId")
        }
        require(method.returnType == Int::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(method.modifiers))
        val handle = lookup.unreflect(method)
        return if (method.parameterCount == 0) MethodHandles.dropArguments(handle, 1, World::class.java) else handle
    }

    fun nextEntityId(unsafe: UnsafeValues, world: World): Int = entityId.invoke(unsafe, world) as Int

    private lateinit var encoder: Method

    private fun accessor(owner: Class<*>, name: String): Any {
        val f = owner.getDeclaredField(name)
        f.isAccessible = true
        val a = f.get(null)
        indices["${owner.simpleName}.$name"] = a.javaClass.getMethod("id").invoke(a) as Int
        return a
    }

    // ---------------------------------------------------------------- sending

    fun handle(player: Player): Any = getHandle.invoke(player)

    fun send(player: Player, packet: Any) {
        val listener = playerConnection.get(handle(player)) ?: return
        listenerSend.invoke(listener, packet)
    }

    fun channel(player: Player): Channel? {
        val listener = playerConnection.get(handle(player)) ?: return null
        val connection = listenerConnection.get(listener) ?: return null
        return connectionChannel.get(connection) as? Channel
    }

    /** Body size of a packet as its codec writes it, plus one byte of packet id; -1 if unknown. */
    fun encodedSize(packet: Any): Int {
        val access = registryAccess ?: return -1
        val codec = encodedSizeCodecField(packet.javaClass) ?: return -1
        val raw = Unpooled.buffer()
        return try {
            val buf = registryBuf.invoke(raw, access)
            encoder.invoke(codec, buf, packet)
            raw.readableBytes() + 1
        } catch (_: Throwable) {
            -1
        } finally {
            raw.release()
        }
    }

    // ---------------------------------------------------------------- packets

    fun addItemFrame(id: Int, x: Double, y: Double, z: Double, down: Boolean): Any =
        addEntity.invoke(id, UUID.randomUUID(), x, y, z, 0f, 0f, itemFrameType, directionData.invoke(if (down) directionDown else directionUp) as Int, vec3Zero, 0.0)

    fun addTextDisplay(id: Int, x: Double, y: Double, z: Double): Any =
        addEntity.invoke(id, UUID.randomUUID(), x, y, z, 0f, 0f, textDisplayType, 0, vec3Zero, 0.0)

    private fun value(accessor: Any, v: Any): Any = dataValueCreate.invoke(null, accessor, v)

    fun frameData(id: Int, down: Boolean, mapId: Int): Any {
        val stack = itemStackCtor.invoke(filledMap)
        itemStackSet.invoke(stack, mapIdComponent, mapIdCtor.invoke(mapId))
        return setEntityData.invoke(id, listOf(
            value(flags, 0x20.toByte()),                       // invisible frame
            value(hangingDirection, if (down) directionDown else directionUp),
            value(frameItem, stack)))
    }

    /** Text display used as a marker carrier: no background, no shadow, unbounded line, full brightness. */
    fun textDisplayData(id: Int, scale: Float): Any = setEntityData.invoke(id, listOf(
        value(textBackground, 0),
        value(textStyle, 0.toByte()),
        value(textLineWidth, 100_000),
        value(displayBillboard, 0.toByte()),
        value(displayBrightness, (15 shl 4) or (15 shl 20)),
        value(displayScale, vector3f.invoke(scale, scale, scale))))

    fun textData(id: Int, component: Component): Any =
        setEntityData.invoke(id, listOf(value(text, asVanilla.invoke(null, component))))

    fun mapPatch(mapId: Int, x: Int, y: Int, w: Int, h: Int, data: ByteArray): Any =
        mapItemData.invoke(mapIdCtor.invoke(mapId), 0.toByte(), true, Optional.empty<Any>(), Optional.of(mapPatch.invoke(x, y, w, h, data)))

    fun remove(vararg ids: Int): Any = removeEntities.invoke(ids)

    fun passengers(vehicle: Int, riders: IntArray): Any {
        val raw = Unpooled.buffer()
        try {
            val buf = friendlyBuf.invoke(raw)
            writeVarInt.invoke(buf, vehicle)
            writeVarIntArray.invoke(buf, riders)
            return decode.invoke(passengersCodec, buf)
        } finally {
            raw.release()
        }
    }

    /** Several packets the client applies within one tick, in order. */
    fun bundle(packets: List<Any>): Any = if (packets.size == 1) packets[0] else bundleCtor.invoke(packets)

    fun isBundle(packet: Any): Boolean = bundleClass.isInstance(packet)

    @Suppress("UNCHECKED_CAST")
    fun bundleParts(packet: Any): List<Any> = (bundleParts.invoke(packet) as Iterable<Any>).toList()

    /** Client-side ARGB of a packed map colour, from the server's own MapColor table. */
    fun packedRgb(packed: Int): Int = (colorFromPacked.invoke(null, packed) as Int) and 0xFFFFFF

    fun isPassengers(packet: Any): Boolean = passengersClass.isInstance(packet)
    fun passengersVehicle(packet: Any): Int = passengersVehicle.invoke(packet) as Int
    fun passengersRiders(packet: Any): IntArray = passengersList.invoke(packet) as IntArray
}

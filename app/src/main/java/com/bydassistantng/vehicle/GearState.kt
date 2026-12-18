package com.bydassistantng.vehicle

import android.content.Context
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

/**
 * Read-only gear read. The car's own framework names the automatic gearbox state in `BYDAutoGearboxDevice`:
 * `getGearboxAutoModeType()` reads 1 P, 2 R, 3 N, 4 D (observed on a DiLink 5.1 car while shifted through P → D → N → R,
 * see `docs/byd-internals/drive-types.md`). The same value is the `Gearbox.GEARBOX_AUTO_MODE_TYPE` state in the car's
 * feature table; the native service is tried as a fallback where the device class is missing or refuses the helper.
 *
 * Unknown (null) is never treated as P: a precondition that needs P refuses when the gear cannot be read.
 */
internal object GearState {
    const val GEARBOX_DEVICE_CLASS = "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice"
    const val GEARBOX_GETTER = "getGearboxAutoModeType"
    const val GEARBOX_FEATURE_NAME = "Gearbox.GEARBOX_AUTO_MODE_TYPE"
    const val PARK = 1
    const val REVERSE = 2
    const val NEUTRAL = 3
    const val DRIVE = 4

    /** The gear value as the user's language names it; unknown values are spelled out. */
    fun name(gear: Int?): String = when (gear) {
        PARK -> "P"
        REVERSE -> "R"
        NEUTRAL -> "N"
        DRIVE -> "D"
        else -> "unknown"
    }

    fun isPark(gear: Int?): Boolean = gear == PARK

    /** The refusal for a park-only command value, or null when the gear is P. An unreadable gear also refuses. */
    fun parkRefusal(command: VehicleCommand, gear: Int?): VehicleDispatchResult? {
        if (isPark(gear)) return null
        val detail = if (gear == null) {
            "The car's gear could not be read, so ${command.displayName} was not operated. It can only be operated in P (Park). Nothing was sent."
        } else {
            "${command.displayName} can only be operated in P (Park); the car is in ${name(gear)}. Nothing was sent."
        }
        return VehicleDispatchResult.Failure(VehicleDispatchError.PRECONDITION_NOT_MET, detail)
    }

    /** Reads the gear, or null when the car's framework or native service cannot be reached. */
    fun read(context: Context): Int? {
        val clazz = runCatching { Class.forName(GEARBOX_DEVICE_CLASS) }.getOrNull()
        if (clazz != null) {
            try {
                val device = clazz.getMethod("getInstance", Context::class.java).invoke(null, context)
                val gear = clazz.getMethod(GEARBOX_GETTER).invoke(device) as? Int
                if (gear != null) return gear
            } catch (e: InvocationTargetException) {
                // The device class may carry a permission check the helper cannot pass; try the native service below.
            } catch (_: Throwable) {
                // Fall through to the native service.
            }
        }
        return readNative(clazz)
    }

    private fun readNative(clazz: Class<*>?): Int? {
        val service = NativeRoute.service() ?: return null
        val featureId = VehicleCommandRegistry.carTable?.get(GEARBOX_FEATURE_NAME)
            ?: CarFeatureIds.idOf("Gearbox", "GEARBOX_AUTO_MODE_TYPE")
            ?: return null
        val deviceType = deviceTypeOf(clazz) ?: return null
        return NativeAnswer.readValue(service.getInt(deviceType, featureId))
    }

    /** Finds the device type constant on the framework class or its superclass when it exposes one. */
    private fun deviceTypeOf(clazz: Class<*>?): Int? {
        var type: Class<*>? = clazz
        while (type != null) {
            for (field in type.declaredFields) {
                if (!Modifier.isStatic(field.modifiers)) continue
                val name = field.name.uppercase()
                if ((name.contains("DEVICE") && name.contains("TYPE")) || name == "DEVICE_TYPE") {
                    runCatching {
                        field.isAccessible = true
                        return (field.get(null) as? Number)?.toInt()
                    }
                }
            }
            type = type.superclass
        }
        return null
    }
}

package com.flymeclose.s24.aidl

import android.graphics.Rect
import android.os.Parcel
import android.os.Parcelable

data class FreeformWindowInfo(
    val hasFreeform: Boolean = false,
    val taskId: Int = -1,
    val packageName: String = "",
    val activityName: String = "",
    val bounds: Rect = Rect(),
    val rootBounds: Rect = Rect(),
    val appBounds: Rect = Rect(),
    val windowingMode: Int = 0,
    val displayId: Int = 0,
    val visible: Boolean = false,
    val focused: Boolean = false,
    val imeVisible: Boolean = false,
    val imeHeight: Int = 0,
    val imeBounds: Rect = Rect(),
    val imeTouchableBounds: Rect = Rect(),
    val imeSource: String = "none",
    val sourceApi: String = "none",
    val timestampMs: Long = 0L,
    val inScreenFreeformCount: Int = 0,
    val inScreenFreeformPackages: List<String> = emptyList(),
    val overlayForceHidden: Boolean = false,
    val overlayHiddenByPackage: String = ""
) : Parcelable {

    internal interface ParcelReader {
        fun readInt(): Int
        fun readLong(): Long
        fun readString(): String?
        fun readStringList(): List<String>
    }

    internal interface ParcelWriter {
        fun writeInt(value: Int)
        fun writeLong(value: Long)
        fun writeString(value: String?)
        fun writeStringList(value: List<String>)
    }

    private class AndroidParcelReader(private val parcel: Parcel) : ParcelReader {
        override fun readInt(): Int = parcel.readInt()
        override fun readLong(): Long = parcel.readLong()
        override fun readString(): String? = parcel.readString()
        override fun readStringList(): List<String> = parcel.createStringArrayList().orEmpty()
    }

    private class AndroidParcelWriter(private val parcel: Parcel) : ParcelWriter {
        override fun writeInt(value: Int) = parcel.writeInt(value)
        override fun writeLong(value: Long) = parcel.writeLong(value)
        override fun writeString(value: String?) = parcel.writeString(value)
        override fun writeStringList(value: List<String>) = parcel.writeStringList(value)
    }

    constructor(parcel: Parcel) : this(AndroidParcelReader(parcel))

    internal constructor(reader: ParcelReader) : this(
        hasFreeform = reader.readInt() != 0,
        taskId = reader.readInt(),
        packageName = reader.readString() ?: "",
        activityName = reader.readString() ?: "",
        bounds = readRectInts(reader),
        rootBounds = readRectInts(reader),
        appBounds = readRectInts(reader),
        windowingMode = reader.readInt(),
        displayId = reader.readInt(),
        visible = reader.readInt() != 0,
        focused = reader.readInt() != 0,
        imeVisible = reader.readInt() != 0,
        imeHeight = reader.readInt(),
        imeBounds = readRectInts(reader),
        imeTouchableBounds = readRectInts(reader),
        imeSource = reader.readString() ?: "none",
        sourceApi = reader.readString() ?: "none",
        timestampMs = reader.readLong(),
        inScreenFreeformCount = reader.readInt(),
        inScreenFreeformPackages = reader.readStringList(),
        overlayForceHidden = reader.readInt() != 0,
        overlayHiddenByPackage = reader.readString() ?: ""
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        writeTo(AndroidParcelWriter(parcel))
    }

    internal fun writeTo(writer: ParcelWriter) {
        writer.writeInt(if (hasFreeform) 1 else 0)
        writer.writeInt(taskId)
        writer.writeString(packageName)
        writer.writeString(activityName)
        writeRectInts(writer, bounds)
        writeRectInts(writer, rootBounds)
        writeRectInts(writer, appBounds)
        writer.writeInt(windowingMode)
        writer.writeInt(displayId)
        writer.writeInt(if (visible) 1 else 0)
        writer.writeInt(if (focused) 1 else 0)
        writer.writeInt(if (imeVisible) 1 else 0)
        writer.writeInt(imeHeight)
        writeRectInts(writer, imeBounds)
        writeRectInts(writer, imeTouchableBounds)
        writer.writeString(imeSource)
        writer.writeString(sourceApi)
        writer.writeLong(timestampMs)
        writer.writeInt(inScreenFreeformCount)
        writer.writeStringList(inScreenFreeformPackages)
        writer.writeInt(if (overlayForceHidden) 1 else 0)
        writer.writeString(overlayHiddenByPackage)
    }

    override fun describeContents(): Int = 0

    fun sameVisualStateAs(other: FreeformWindowInfo): Boolean {
        return hasFreeform == other.hasFreeform &&
            taskId == other.taskId &&
            packageName == other.packageName &&
            activityName == other.activityName &&
            rectEquals(bounds, other.bounds) &&
            rectEquals(rootBounds, other.rootBounds) &&
            rectEquals(appBounds, other.appBounds) &&
            windowingMode == other.windowingMode &&
            displayId == other.displayId &&
            visible == other.visible &&
            focused == other.focused &&
            imeVisible == other.imeVisible &&
            imeHeight == other.imeHeight &&
            rectEquals(imeBounds, other.imeBounds) &&
            rectEquals(imeTouchableBounds, other.imeTouchableBounds) &&
            inScreenFreeformCount == other.inScreenFreeformCount &&
            inScreenFreeformPackages == other.inScreenFreeformPackages &&
            overlayForceHidden == other.overlayForceHidden &&
            overlayHiddenByPackage == other.overlayHiddenByPackage
    }

    fun sameOverlayGeometryAs(other: FreeformWindowInfo): Boolean {
        return hasFreeform == other.hasFreeform &&
            taskId == other.taskId &&
            packageName == other.packageName &&
            rectEquals(bounds, other.bounds) &&
            windowingMode == other.windowingMode &&
            displayId == other.displayId &&
            visible == other.visible &&
            imeVisible == other.imeVisible &&
            imeHeight == other.imeHeight &&
            rectEquals(imeBounds, other.imeBounds) &&
            rectEquals(imeTouchableBounds, other.imeTouchableBounds) &&
            inScreenFreeformCount == other.inScreenFreeformCount &&
            overlayForceHidden == other.overlayForceHidden &&
            overlayHiddenByPackage == other.overlayHiddenByPackage
    }

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<FreeformWindowInfo> {
            override fun createFromParcel(parcel: Parcel): FreeformWindowInfo {
                return FreeformWindowInfo(parcel)
            }

            override fun newArray(size: Int): Array<FreeformWindowInfo?> {
                return arrayOfNulls(size)
            }
        }

        private fun rectEquals(a: Rect, b: Rect): Boolean {
            return a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom
        }

        private fun readRectInts(reader: ParcelReader): Rect {
            val l = reader.readInt()
            val t = reader.readInt()
            val r = reader.readInt()
            val b = reader.readInt()
            return Rect().apply {
                left = l
                top = t
                right = r
                bottom = b
            }
        }

        private fun writeRectInts(writer: ParcelWriter, rect: Rect) {
            writer.writeInt(rect.left)
            writer.writeInt(rect.top)
            writer.writeInt(rect.right)
            writer.writeInt(rect.bottom)
        }
    }
}

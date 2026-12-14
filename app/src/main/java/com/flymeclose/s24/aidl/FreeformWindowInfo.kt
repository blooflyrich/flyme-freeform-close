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
    val imeSource: String = "none",
    val sourceApi: String = "none",
    val timestampMs: Long = 0L,
    val inScreenFreeformCount: Int = 0,
    val inScreenFreeformPackages: List<String> = emptyList(),
    val overlayForceHidden: Boolean = false,
    val overlayHiddenByPackage: String = ""
) : Parcelable {

    constructor(parcel: Parcel) : this(
        hasFreeform = parcel.readInt() != 0,
        taskId = parcel.readInt(),
        packageName = parcel.readString() ?: "",
        activityName = parcel.readString() ?: "",
        bounds = readRectInts(parcel),
        rootBounds = readRectInts(parcel),
        appBounds = readRectInts(parcel),
        windowingMode = parcel.readInt(),
        displayId = parcel.readInt(),
        visible = parcel.readInt() != 0,
        focused = parcel.readInt() != 0,
        imeVisible = parcel.readInt() != 0,
        imeHeight = parcel.readInt(),
        imeBounds = readRectInts(parcel),
        imeSource = parcel.readString() ?: "none",
        sourceApi = parcel.readString() ?: "none",
        timestampMs = parcel.readLong(),
        inScreenFreeformCount = parcel.readInt(),
        inScreenFreeformPackages = parcel.createStringArrayList().orEmpty(),
        overlayForceHidden = parcel.readInt() != 0,
        overlayHiddenByPackage = parcel.readString() ?: ""
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(if (hasFreeform) 1 else 0)
        parcel.writeInt(taskId)
        parcel.writeString(packageName)
        parcel.writeString(activityName)
        writeRectInts(parcel, bounds)
        writeRectInts(parcel, rootBounds)
        writeRectInts(parcel, appBounds)
        parcel.writeInt(windowingMode)
        parcel.writeInt(displayId)
        parcel.writeInt(if (visible) 1 else 0)
        parcel.writeInt(if (focused) 1 else 0)
        parcel.writeInt(if (imeVisible) 1 else 0)
        parcel.writeInt(imeHeight)
        writeRectInts(parcel, imeBounds)
        parcel.writeString(imeSource)
        parcel.writeString(sourceApi)
        parcel.writeLong(timestampMs)
        parcel.writeInt(inScreenFreeformCount)
        parcel.writeStringList(inScreenFreeformPackages)
        parcel.writeInt(if (overlayForceHidden) 1 else 0)
        parcel.writeString(overlayHiddenByPackage)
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

        private fun readRectInts(parcel: Parcel): Rect {
            val left = parcel.readInt()
            val top = parcel.readInt()
            val right = parcel.readInt()
            val bottom = parcel.readInt()
            return Rect(left, top, right, bottom)
        }

        private fun writeRectInts(parcel: Parcel, rect: Rect) {
            parcel.writeInt(rect.left)
            parcel.writeInt(rect.top)
            parcel.writeInt(rect.right)
            parcel.writeInt(rect.bottom)
        }
    }
}

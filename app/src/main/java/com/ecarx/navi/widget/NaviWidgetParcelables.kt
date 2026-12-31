package com.ecarx.navi.widget

import android.os.Parcel
import android.os.Parcelable

/**
 * 与 23 款领克 08 原车地图（`com.flyme.auto.map`）`NaviWidgetService` AIDL 字节级一致的 Parcelable 契约。
 * 类名与字段读写顺序严格按原车地图静态协议定义，供跨进程 `INaviWidgetCallback` 零误差反序列化。
 */
class NaviWidgetData() : Parcelable {
    var type: Int = 0
    var code: Int = 0
    var message: String? = null
    var tbtData: NaviWidgetTbtData? = null
    var routeData: NaviWidgetConditionData? = null
    var energyTypeData: NaviEnergyTypeData? = null

    @Suppress("DEPRECATION")
    private constructor(parcel: Parcel) : this() {
        type = parcel.readInt()
        code = parcel.readInt()
        message = parcel.readString()
        tbtData = parcel.readParcelable(NaviWidgetTbtData::class.java.classLoader)
        routeData = parcel.readParcelable(NaviWidgetConditionData::class.java.classLoader)
        energyTypeData = parcel.readParcelable(NaviEnergyTypeData::class.java.classLoader)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(type)
        parcel.writeInt(code)
        parcel.writeString(message)
        parcel.writeParcelable(tbtData, flags)
        parcel.writeParcelable(routeData, flags)
        parcel.writeParcelable(energyTypeData, flags)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetData> = object : Parcelable.Creator<NaviWidgetData> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetData = NaviWidgetData(parcel)
            override fun newArray(size: Int): Array<NaviWidgetData?> = arrayOfNulls(size)
        }
    }
}

class NaviWidgetTbtData() : Parcelable {
    var progress: Float = 0f
    var roadName: String? = null
    var distance: String? = null
    var distanceUnit: String? = null
    var entrance: String? = null
    var nextDistance: String? = null
    var nextDistanceUnit: String? = null
    var gpsStatus: Boolean = false
    var maneuverId: Long = 0L
    var nextManeuverId: Long = 0L
    var lastDistance: String? = null
    var lastTime: String? = null
    var arrivalTime: String? = null
    var crossStatus: Boolean = false
    var laneList: List<NaviWidgetLaneData>? = null
    var etaList: List<NaviWidgetETAData>? = null
    var energyCanArrive: Boolean = false
    var etaFontSize: Int = 0
    var carType: Int = 0

    private constructor(parcel: Parcel) : this() {
        progress = parcel.readFloat()
        roadName = parcel.readString()
        distance = parcel.readString()
        distanceUnit = parcel.readString()
        entrance = parcel.readString()
        nextDistance = parcel.readString()
        nextDistanceUnit = parcel.readString()
        gpsStatus = parcel.readByte().toInt() != 0
        maneuverId = parcel.readLong()
        nextManeuverId = parcel.readLong()
        lastDistance = parcel.readString()
        lastTime = parcel.readString()
        arrivalTime = parcel.readString()
        crossStatus = parcel.readByte().toInt() != 0
        laneList = parcel.createTypedArrayList(NaviWidgetLaneData.CREATOR)
        etaList = parcel.createTypedArrayList(NaviWidgetETAData.CREATOR)
        energyCanArrive = parcel.readByte().toInt() != 0
        etaFontSize = parcel.readInt()
        carType = parcel.readInt()
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeFloat(progress)
        parcel.writeString(roadName)
        parcel.writeString(distance)
        parcel.writeString(distanceUnit)
        parcel.writeString(entrance)
        parcel.writeString(nextDistance)
        parcel.writeString(nextDistanceUnit)
        parcel.writeByte(if (gpsStatus) 1 else 0)
        parcel.writeLong(maneuverId)
        parcel.writeLong(nextManeuverId)
        parcel.writeString(lastDistance)
        parcel.writeString(lastTime)
        parcel.writeString(arrivalTime)
        parcel.writeByte(if (crossStatus) 1 else 0)
        parcel.writeTypedList(laneList)
        parcel.writeTypedList(etaList)
        parcel.writeByte(if (energyCanArrive) 1 else 0)
        parcel.writeInt(etaFontSize)
        parcel.writeInt(carType)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetTbtData> = object : Parcelable.Creator<NaviWidgetTbtData> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetTbtData = NaviWidgetTbtData(parcel)
            override fun newArray(size: Int): Array<NaviWidgetTbtData?> = arrayOfNulls(size)
        }
    }
}

class NaviWidgetLaneData() : Parcelable {
    var extensionRes: String? = null
    var isBack: Boolean = false
    var isOptimal: Boolean = false
    var laneRes: String? = null

    private constructor(parcel: Parcel) : this() {
        extensionRes = parcel.readString()
        isBack = parcel.readByte().toInt() != 0
        isOptimal = parcel.readByte().toInt() != 0
        laneRes = parcel.readString()
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(extensionRes)
        parcel.writeByte(if (isBack) 1 else 0)
        parcel.writeByte(if (isOptimal) 1 else 0)
        parcel.writeString(laneRes)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetLaneData> = object : Parcelable.Creator<NaviWidgetLaneData> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetLaneData = NaviWidgetLaneData(parcel)
            override fun newArray(size: Int): Array<NaviWidgetLaneData?> = arrayOfNulls(size)
        }
    }
}

class NaviWidgetETAData() : Parcelable {
    var type: Int = 0
    var name: String? = null
    var time: String? = null
    var dist: String? = null
    var arriveTime: String? = null
    var energyConsumptionAvailable: Boolean = false
    var batteryRemain: Int = 0
    var mileageRemain: Int = 0
    var mileageRemainText: String? = null
    var chargeNo: Int = 0

    private constructor(parcel: Parcel) : this() {
        type = parcel.readInt()
        name = parcel.readString()
        time = parcel.readString()
        dist = parcel.readString()
        arriveTime = parcel.readString()
        energyConsumptionAvailable = parcel.readByte().toInt() != 0
        batteryRemain = parcel.readInt()
        mileageRemain = parcel.readInt()
        mileageRemainText = parcel.readString()
        chargeNo = parcel.readInt()
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(type)
        parcel.writeString(name)
        parcel.writeString(time)
        parcel.writeString(dist)
        parcel.writeString(arriveTime)
        parcel.writeByte(if (energyConsumptionAvailable) 1 else 0)
        parcel.writeInt(batteryRemain)
        parcel.writeInt(mileageRemain)
        parcel.writeString(mileageRemainText)
        parcel.writeInt(chargeNo)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetETAData> = object : Parcelable.Creator<NaviWidgetETAData> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetETAData = NaviWidgetETAData(parcel)
            override fun newArray(size: Int): Array<NaviWidgetETAData?> = arrayOfNulls(size)
        }
    }
}

class NaviWidgetConditionData() : Parcelable {
    var type: Int = 0
    var remindTime: String? = null
    var roadConditionList: List<NaviWidgetConditionItem>? = null

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private constructor(parcel: Parcel) : this() {
        type = parcel.readInt()
        remindTime = parcel.readString()
        val list = ArrayList<NaviWidgetConditionItem>()
        parcel.readList(list, NaviWidgetConditionItem::class.java.classLoader)
        roadConditionList = list
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(type)
        parcel.writeString(remindTime)
        parcel.writeList(roadConditionList)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetConditionData> = object : Parcelable.Creator<NaviWidgetConditionData> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetConditionData = NaviWidgetConditionData(parcel)
            override fun newArray(size: Int): Array<NaviWidgetConditionData?> = arrayOfNulls(size)
        }
    }
}

class NaviWidgetConditionItem() : Parcelable {
    var curItemDistance: Int = 0
    var roadConditionType: Int = 0

    private constructor(parcel: Parcel) : this() {
        curItemDistance = parcel.readInt()
        roadConditionType = parcel.readInt()
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(curItemDistance)
        parcel.writeInt(roadConditionType)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviWidgetConditionItem> = object : Parcelable.Creator<NaviWidgetConditionItem> {
            override fun createFromParcel(parcel: Parcel): NaviWidgetConditionItem = NaviWidgetConditionItem(parcel)
            override fun newArray(size: Int): Array<NaviWidgetConditionItem?> = arrayOfNulls(size)
        }
    }
}

class NaviEnergyTypeData() : Parcelable {
    var energyType: Int = 0

    private constructor(parcel: Parcel) : this() {
        energyType = parcel.readInt()
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(energyType)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NaviEnergyTypeData> = object : Parcelable.Creator<NaviEnergyTypeData> {
            override fun createFromParcel(parcel: Parcel): NaviEnergyTypeData = NaviEnergyTypeData(parcel)
            override fun newArray(size: Int): Array<NaviEnergyTypeData?> = arrayOfNulls(size)
        }
    }
}

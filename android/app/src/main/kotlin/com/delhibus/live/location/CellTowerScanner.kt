package com.delhibus.live.location

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.TelephonyManager
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads serving and neighbor cellular tower identities (LTE, 5G NR, WCDMA, GSM)
 * using ACCESS_FINE_LOCATION without requiring READ_PHONE_STATE.
 */
object CellTowerScanner {
    @SuppressLint("MissingPermission")
    suspend fun scanCells(context: Context): List<ObservedCell> {
        if (!LocationHelper.hasFineLocationPermission(context)) return emptyList()
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return emptyList()

        val rawList: List<CellInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            withTimeoutOrNull(2_500L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        tm.requestCellInfoUpdate(
                            context.mainExecutor,
                            object : TelephonyManager.CellInfoCallback() {
                                override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                                    if (cont.isActive) cont.resume(cellInfo)
                                }

                                override fun onError(errorCode: Int, detail: Throwable?) {
                                    @Suppress("DEPRECATION")
                                    val fallback = runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
                                    if (cont.isActive) cont.resume(fallback)
                                }
                            },
                        )
                    }.onFailure {
                        @Suppress("DEPRECATION")
                        val fallback = runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
                        if (cont.isActive) cont.resume(fallback)
                    }
                }
            }.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
        }

        return rawList
            .mapNotNull { toObservedCell(it) }
            .distinctBy { it.key }
            .sortedWith(compareByDescending<ObservedCell> { it.isRegistered }.thenByDescending { it.dbm })
    }

    private fun toObservedCell(info: CellInfo): ObservedCell? {
        return when {
            info is CellInfoLte -> {
                val id = info.cellIdentity
                val ci = id.ci
                val tac = id.tac
                if (!isValidInt(ci) || !isValidInt(tac)) return null
                val mcc = id.mccString ?: "000"
                val mnc = id.mncString ?: "00"
                ObservedCell(
                    key = "LTE:$mcc-$mnc-$tac-$ci",
                    dbm = info.cellSignalStrength.dbm.coerceIn(-140, -30),
                    isRegistered = info.isRegistered,
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is CellInfoNr -> {
                val id = info.cellIdentity as? CellIdentityNr ?: return null
                val nci = id.nci
                val tac = id.tac
                if (nci == CellInfo.UNAVAILABLE_LONG || nci <= 0L || !isValidInt(tac)) return null
                val mcc = id.mccString ?: "000"
                val mnc = id.mncString ?: "00"
                ObservedCell(
                    key = "NR:$mcc-$mnc-$tac-$nci",
                    dbm = info.cellSignalStrength.dbm.coerceIn(-140, -30),
                    isRegistered = info.isRegistered,
                )
            }
            info is CellInfoWcdma -> {
                val id = info.cellIdentity
                val cid = id.cid
                val lac = id.lac
                if (!isValidInt(cid) || !isValidInt(lac)) return null
                val mcc = id.mccString ?: "000"
                val mnc = id.mncString ?: "00"
                ObservedCell(
                    key = "WCDMA:$mcc-$mnc-$lac-$cid",
                    dbm = info.cellSignalStrength.dbm.coerceIn(-140, -30),
                    isRegistered = info.isRegistered,
                )
            }
            info is CellInfoGsm -> {
                val id = info.cellIdentity
                val cid = id.cid
                val lac = id.lac
                if (!isValidInt(cid) || !isValidInt(lac)) return null
                val mcc = id.mccString ?: "000"
                val mnc = id.mncString ?: "00"
                ObservedCell(
                    key = "GSM:$mcc-$mnc-$lac-$cid",
                    dbm = info.cellSignalStrength.dbm.coerceIn(-140, -30),
                    isRegistered = info.isRegistered,
                )
            }
            else -> null
        }
    }

    private fun isValidInt(value: Int): Boolean {
        return value != CellInfo.UNAVAILABLE && value != Int.MAX_VALUE && value > 0
    }
}

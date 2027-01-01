package com.tree.slipring.studio

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import java.util.zip.GZIPInputStream

/** The looks travel through the Wearable data layer, which delivers them whenever the watch is next in reach. */
object Tilemail {
    const val PATH = "/slipring/tiles"

    /** Blocking; call it from a background thread. */
    fun open(context: Context, item: DataItem) {
        val map = DataMapItem.fromDataItem(item).dataMap
        val stamp = map.getLong("at")
        val store = context.getSharedPreferences("tiles", Context.MODE_PRIVATE)
        if (stamp == store.getLong("stamp", 0)) return
        val asset: Asset = map.getAsset("looks") ?: return
        val stream = Tasks.await(Wearable.getDataClient(context).getFdForAsset(asset)).inputStream
        Looks.save(context, GZIPInputStream(stream).bufferedReader().use { it.readText() })
        store.edit().putLong("stamp", stamp).apply()
    }

    /** Looks for something that arrived while the app could not be woken. */
    fun collect(context: Context) {
        val items = Tasks.await(Wearable.getDataClient(context).getDataItems(Uri.parse("wear://*$PATH")))
        try { for (item in items) open(context, item) } finally { items.release() }
    }
}

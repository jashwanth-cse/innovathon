package org.accesspath.prototype

import android.content.Context
import org.json.JSONObject

object CampusPackReader {
    fun bundled(context: Context): CampusPack = context.assets.open("campus.accesspack").bufferedReader().use { read(it.readText()) }

    fun read(text: String): CampusPack {
        require(text.length in 1..500_000) { "Pack exceeds size limit" }
        val json = JSONObject(text)
        require(json.getInt("schema_version") == 1) { "Unsupported pack version" }
        val frame = json.getJSONObject("coordinate_system")
        require(frame.getString("unit") == "metre" && frame.getString("origin") == "top-left")
        val floorsJson = json.getJSONArray("floors")
        val floors = (0 until floorsJson.length()).map { floorsJson.getJSONObject(it).getString("id") }
        val nodesJson = json.getJSONArray("nodes")
        val nodes = (0 until nodesJson.length()).map { index ->
            val item = nodesJson.getJSONObject(index)
            CampusNode(item.getString("id"), item.getString("name"), item.getString("floor"),
                CampusPoint(item.getDouble("x"), item.getDouble("y")),
                if (item.isNull("facility")) null else item.getString("facility"))
        }
        val edgesJson = json.getJSONArray("edges")
        val edges = (0 until edgesJson.length()).map { index ->
            val item = edgesJson.getJSONObject(index)
            val hazardsJson = item.getJSONArray("hazards")
            CampusEdge(item.getString("id"), item.getString("from"), item.getString("to"), item.getDouble("length_m"),
                (0 until hazardsJson.length()).map { hazardsJson.getString(it) }, item.getBoolean("accessible"))
        }
        val roomsJson = json.getJSONArray("rooms")
        val rooms = (0 until roomsJson.length()).map { index ->
            val item = roomsJson.getJSONObject(index)
            CampusRoom(item.getString("id"), item.getString("label"), item.getDouble("x"), item.getDouble("y"),
                item.getDouble("width"), item.getDouble("height"))
        }
        val pack = CampusPack(json.getString("id"), json.getString("name"), json.getString("disclaimer"),
            frame.getDouble("width"), frame.getDouble("height"), floors, nodes, edges, rooms, json.getString("floor_svg"))
        pack.validate()
        require(pack.svg.startsWith("<svg") && !pack.svg.contains("<script", ignoreCase = true))
        return pack
    }
}

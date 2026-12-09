package cl.rodrigo.autolauncher

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.color
import org.maplibre.android.style.expressions.Expression.exponential
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.PropertyFactory as P
import org.maplibre.android.style.layers.PropertyValue
import android.graphics.Color

/**
 * Estilo "Mirage" del mapa: se aplica encima del estilo oscuro de OpenFreeMap (mismos datos,
 * mismas descargas sin internet) y lo recolorea como el tema oscuro de Mapsforge:
 * manzanas gris oscuro, calles gris claro, avenidas principales doradas, parques verdes,
 * agua azul petróleo y nombres de calles en blanco.
 */
object MirageMapStyle {
    private val GOLD = Color.parseColor("#C9A15E")
    private val GOLD_CASE = Color.parseColor("#6E5530")
    private val STREET = Color.parseColor("#6A6E78")
    private val STREET_MAJOR = Color.parseColor("#8C909A")
    private val CASING = Color.parseColor("#24262C")

    fun apply(style: Style) {
        fun layer(id: String, vararg props: PropertyValue<*>) {
            try { style.getLayer(id)?.setProperties(*props) } catch (e: Throwable) { Diag.add("MAPA Mirage $id: $e") }
        }
        fun width(z13: Float, z16: Float, z18: Float): Expression =
            interpolate(exponential(1.4f), zoom(), stop(13, z13), stop(16, z16), stop(18, z18))

        // Fondo, suelo y agua
        layer("background", P.backgroundColor("#2E3037"))
        layer("landuse_residential", P.fillColor("#33363D"))
        layer("landcover_wood", P.fillColor("#2F4634"), P.fillOpacity(0.9f))
        layer("landuse_park", P.fillColor("#355238"), P.fillOpacity(0.9f))
        layer("water", P.fillColor("#1E3444"))
        layer("waterway", P.lineColor("#1E3444"))
        layer("water_name", P.textColor("#8FB3C9"), P.textHaloColor("#1E3444"), P.textHaloWidth(1.2f))
        layer("building", P.fillColor("#3A3D45"), P.fillOutlineColor("#45484F"))
        layer("aeroway-area", P.fillColor("#34363D"))
        layer("aeroway-runway", P.lineColor("#4A4D55"))
        layer("aeroway-taxiway", P.lineColor("#41444B"))
        layer("road_area_pier", P.fillColor("#2E3037"))
        layer("road_pier", P.lineColor("#2E3037"))

        // Calles: más anchas y claras que el estilo oscuro original
        layer("highway_path", P.lineColor("#4C4F57"))
        layer("highway_minor", P.lineColor(STREET), P.lineWidth(width(1.2f, 5f, 14f)))
        layer("highway_major_casing", P.lineColor(CASING), P.lineWidth(width(3f, 9f, 22f)))
        // Avenidas principales (troncales y primarias) en dorado; el resto gris claro
        layer("highway_major_inner",
            P.lineColor(match(get("class"), color(STREET_MAJOR),
                stop(literal("trunk"), color(GOLD)), stop(literal("primary"), color(GOLD)))),
            P.lineWidth(width(2f, 7f, 18f)))
        layer("highway_major_subtle", P.lineColor(STREET_MAJOR))
        layer("highway_motorway_casing", P.lineColor(GOLD_CASE), P.lineWidth(width(4f, 11f, 26f)))
        layer("highway_motorway_inner", P.lineColor(color(GOLD)), P.lineWidth(width(2.5f, 8f, 20f)))
        layer("highway_motorway_subtle", P.lineColor(GOLD))
        for (id in listOf("railway", "railway_minor", "railway_transit")) layer(id, P.lineColor("#55585F"))
        for (id in listOf("railway_dashline", "railway_minor_dashline", "railway_transit_dashline"))
            layer(id, P.lineColor("#2E3037"))

        // Nombres
        layer("highway_name_other", P.textColor("#ECECF0"), P.textHaloColor("#22242A"), P.textHaloWidth(1.6f))
        layer("highway_name_motorway", P.textColor("#F5E6C8"), P.textHaloColor("#3A2E1A"), P.textHaloWidth(1.6f))
        for (id in listOf("place_other", "place_suburb", "place_village", "place_town", "place_city",
                "place_city_large", "place_state", "place_country_other", "place_country_minor", "place_country_major"))
            layer(id, P.textColor("#DCDCE2"), P.textHaloColor("#22242A"), P.textHaloWidth(1.4f))
        layer("boundary_state", P.lineColor("#55585F"))
    }
}

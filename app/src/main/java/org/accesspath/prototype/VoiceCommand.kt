package org.accesspath.prototype

sealed interface VoiceCommand {
    data object CountCurrency : VoiceCommand
    data object Explore : VoiceCommand
    data class Find(val target: String) : VoiceCommand
    data class Route(val destination: String) : VoiceCommand
    data object Facilities : VoiceCommand
    data object Alternate : VoiceCommand
    data object Pause : VoiceCommand
    data object Resume : VoiceCommand
    data object WhereAmI : VoiceCommand
    data object CampusMap : VoiceCommand
    data object SritMap : VoiceCommand
    data class SritDestination(val name: String) : VoiceCommand
    data class CampusDestination(val id: String) : VoiceCommand
    data class CampusProfileChoice(val profile: CampusProfile) : VoiceCommand
    data object CampusConfirmHazards : VoiceCommand
    data object CampusStartSimulation : VoiceCommand
    data object CampusNextStep : VoiceCommand
    data object CampusReroute : VoiceCommand
    data object NearbyFacilities : VoiceCommand
    data class OutdoorFacility(val number: Int) : VoiceCommand
    data class ConfirmCheckpoint(val node: String) : VoiceCommand
    data object Repeat : VoiceCommand
    data object Stop : VoiceCommand
    data object Home : VoiceCommand
    data object Tamil : VoiceCommand
    data object English : VoiceCommand
    data object Unknown : VoiceCommand
}

object VoiceCommandRouter {
    fun parse(raw: String): VoiceCommand {
        val q = raw.lowercase().trim()
        return when {
            q.contains("stop") || q.contains("நிறுத்து") -> VoiceCommand.Stop
            q.contains("count my money") || q.contains("identify this note") || q.contains("how much money do i have") -> VoiceCommand.CountCurrency
            q.contains("open campus map") || q.contains("srit map") || q.contains("campus map") -> VoiceCommand.SritMap
            q.contains("choose accessible route") || q.contains("accessibility first") -> VoiceCommand.CampusProfileChoice(CampusProfile.ACCESSIBILITY_FIRST)
            q.contains("choose shortest route") || q.contains("shortest route") -> VoiceCommand.CampusProfileChoice(CampusProfile.SHORTEST)
            q.contains("confirm shortest route") || q.contains("confirm mapped hazards") -> VoiceCommand.CampusConfirmHazards
            q.contains("start simulation") || q.contains("simulate route") -> VoiceCommand.CampusStartSimulation
            q.contains("next step") || q.contains("advance simulation") -> VoiceCommand.CampusNextStep
            q.contains("reroute") || q.contains("route blocked") -> VoiceCommand.CampusReroute
            q.contains("pause") -> VoiceCommand.Pause
            q.contains("resume") || q.contains("continue navigation") -> VoiceCommand.Resume
            q.contains("where am i") || q.contains("current location") -> VoiceCommand.WhereAmI
            q.contains("nearby facilities") || q.contains("facilities near me") || q.contains("nearby places") -> VoiceCommand.NearbyFacilities
            q.contains("first facility") || q.contains("facility one") -> VoiceCommand.OutdoorFacility(0)
            q.contains("second facility") || q.contains("facility two") -> VoiceCommand.OutdoorFacility(1)
            q.contains("third facility") || q.contains("facility three") -> VoiceCommand.OutdoorFacility(2)
            q.contains("confirm entrance") -> VoiceCommand.ConfirmCheckpoint("entrance")
            q.contains("confirm restroom") -> VoiceCommand.ConfirmCheckpoint("restroom")
            q.contains("repeat") -> VoiceCommand.Repeat
            q.contains("tamil") || q.contains("தமிழ்") -> VoiceCommand.Tamil
            q.contains("english") -> VoiceCommand.English
            q.contains("home") -> VoiceCommand.Home
            q.contains("another route") || q.contains("alternative route") || q.contains("blocked") -> VoiceCommand.Alternate
            q.contains("bottle") -> VoiceCommand.Find("bottle")
            q.contains("chair") -> VoiceCommand.Find("chair")
            q.contains("person") -> VoiceCommand.Find("person")
            q.contains("backpack") -> VoiceCommand.Find("backpack")
            q.contains("cup") -> VoiceCommand.Find("cup")
            q.contains("explore") || q.contains("surroundings") || q.contains("in front") -> VoiceCommand.Explore
            q.contains("sample restroom") -> VoiceCommand.Route("restroom")
            listOf("canteen", "parking", "auditorium", "hostel", "washroom", "stage", "point 2", "sri ramakrishna").any { it in q } -> VoiceCommand.SritDestination(q)
            q.contains("library") -> VoiceCommand.CampusDestination("library")
            q.contains("restroom") || q.contains("toilet") -> VoiceCommand.SritDestination("washroom")
            q.contains("reception") -> VoiceCommand.Route("reception")
            q.contains("water") -> VoiceCommand.Route("water")
            q.contains("help desk") -> VoiceCommand.Route("help")
            q.contains("elevator") || q.contains("lift") -> VoiceCommand.Route("elevator")
            q.contains("facility") || q.contains("facilities") -> VoiceCommand.Facilities
            else -> VoiceCommand.Unknown
        }
    }
}

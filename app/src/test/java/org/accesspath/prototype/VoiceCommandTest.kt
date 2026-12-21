package org.accesspath.prototype

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandTest {
    @Test fun routesToCampusRestroom() = assertEquals(VoiceCommand.CampusDestination("restroom"), VoiceCommandRouter.parse("Take me to the nearest restroom"))
    @Test fun sampleRouteRemainsAvailable() = assertEquals(VoiceCommand.Route("restroom"), VoiceCommandRouter.parse("Take me to sample restroom"))
    @Test fun opensCampusMap() = assertEquals(VoiceCommand.CampusMap, VoiceCommandRouter.parse("Open campus map"))
    @Test fun choosesAccessibleProfile() = assertEquals(VoiceCommand.CampusProfileChoice(CampusProfile.ACCESSIBILITY_FIRST), VoiceCommandRouter.parse("Choose accessible route"))
    @Test fun reroutesCampus() = assertEquals(VoiceCommand.CampusReroute, VoiceCommandRouter.parse("Reroute"))
    @Test fun findsSupportedBottle() = assertEquals(VoiceCommand.Find("bottle"), VoiceCommandRouter.parse("Find my water bottle"))
    @Test fun stopTakesPriority() = assertEquals(VoiceCommand.Stop, VoiceCommandRouter.parse("Stop finding the bottle"))
    @Test fun alternativeRoute() = assertEquals(VoiceCommand.Alternate, VoiceCommandRouter.parse("Is there another route?"))
    @Test fun unknownRemainsUnknown() = assertEquals(VoiceCommand.Unknown, VoiceCommandRouter.parse("Find a hospital nearby"))
    @Test fun nearbyFacilitiesAreDistinctFromSample() = assertEquals(VoiceCommand.NearbyFacilities, VoiceCommandRouter.parse("Find nearby facilities"))
    @Test fun firstMappedFacilitySelection() = assertEquals(VoiceCommand.OutdoorFacility(0), VoiceCommandRouter.parse("Navigate to the first facility"))
}

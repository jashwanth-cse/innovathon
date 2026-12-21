package org.accesspath.prototype

import org.junit.Assert.assertTrue
import org.junit.Test

class CampusProjectionTest {
    @Test fun higherGeometryProjectsAboveItsBase() {
        val p = CampusProjection(50.0, 35.0)
        val base = p.project(CampusPoint(10.0, 10.0))
        val roof = p.project(CampusPoint(10.0, 10.0), 4.0)
        assertTrue(roof.y < base.y)
    }

    @Test fun nearPointsAppearFartherFromCentre() {
        val p = CampusProjection(50.0, 35.0)
        val near = p.project(CampusPoint(35.0, 30.0))
        val far = p.project(CampusPoint(35.0, 5.0))
        assertTrue(near.x > far.x)
    }
}

package org.admany.lc2h.util.runtime;

import mcjty.lostcities.config.LostCityProfile;

public record CityFactorKey(Object scope, LostCityProfile profile, long packed) {
}

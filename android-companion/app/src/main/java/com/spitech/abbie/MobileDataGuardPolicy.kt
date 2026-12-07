package com.spitech.abbie

/** Pure allow-list policy shared by the VPN service and unit tests. */
internal object MobileDataGuardPolicy {
    fun excludedFromVpn(allowedPackages: Set<String>, ownPackage: String): Set<String> =
        allowedPackages + ownPackage

    fun shouldBeBlocked(packageName: String, allowedPackages: Set<String>, ownPackage: String): Boolean =
        packageName != ownPackage && packageName !in allowedPackages
}

package pl.jclab.refio.testutil

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.services.ConfigService
import java.net.InetAddress

/** A real gate with the no-egress flag fixed for the run, so it needs no database. */
fun testNetworkPolicy(
    noEgress: Boolean,
    resolveAll: (String) -> Array<InetAddress> = InetAddress::getAllByName
): NetworkPolicy = NetworkPolicy(
    ConfigService(
        ConfigRepository(),
        runConfigOverrides = mapOf(ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key to noEgress.toString())
    ),
    resolveAll = resolveAll
)

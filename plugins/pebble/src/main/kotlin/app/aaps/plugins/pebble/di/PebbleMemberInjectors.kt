package app.aaps.plugins.pebble.di

import app.aaps.core.interfaces.di.FeatureMemberInjectors
import app.aaps.plugins.pebble.PebbleListenerService
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoMap
import dev.zacsweers.metro.MembersInjector
import dev.zacsweers.metro.Provides

@ContributesTo(AppScope::class)
@BindingContainer
object PebbleMemberInjectors {

    @Provides
    @FeatureMemberInjectors
    @IntoMap
    @ClassKey(PebbleListenerService::class)
    fun bindPebbleListenerService(
        injector: MembersInjector<PebbleListenerService>
    ): MembersInjector<*> = injector
}

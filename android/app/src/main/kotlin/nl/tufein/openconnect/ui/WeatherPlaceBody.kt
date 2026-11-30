package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.weather.PlaceSearch
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.PlaceSearchUi

/**
 * v1.56.0 (B14): *Place for the weather*, under the weather switch. A watch without a position fix asks for weather
 * without a place; with a place chosen here the phone answers anyway. The person types a name, taps *Search*, and picks
 * one of at most five answers; only the typed name leaves the phone, and what is kept is that name and a place rounded
 * to about a kilometre. The place the watch names itself always wins.
 */
@Composable
fun WeatherPlaceBody(
    g: GarminBleUi,
    onSearch: (String) -> Unit,
    onChoose: (WeatherPlace) -> Unit,
    onForget: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val canSearch = query.trim().length >= PlaceSearch.MIN_QUERY && g.placeSearch !is PlaceSearchUi.Searching
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.watch_weather_place_title), style = MaterialTheme.typography.bodyMedium)
        val saved = g.weatherPlace
        Text(
            if (saved == null) stringResource(R.string.watch_weather_place_none) else stringResource(R.string.watch_weather_place_saved, saved.label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("watch-weather-place"),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(PlaceSearch.MAX_QUERY) },
            label = { Text(stringResource(R.string.watch_weather_place_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (canSearch) onSearch(query) }),
            modifier = Modifier.fillMaxWidth().testTag("watch-weather-place-query"),
        )
        SecondaryButton(
            onClick = { onSearch(query) },
            enabled = canSearch,
            modifier = Modifier.fillMaxWidth().testTag("watch-weather-place-search"),
        ) { Text(stringResource(R.string.watch_weather_place_search)) }
        when (val search = g.placeSearch) {
            PlaceSearchUi.Idle -> Unit
            PlaceSearchUi.Searching -> Text(
                stringResource(R.string.watch_weather_place_searching),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("watch-weather-place-searching"),
            )
            PlaceSearchUi.Failed -> Text(
                stringResource(R.string.watch_weather_place_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("watch-weather-place-failed"),
            )
            is PlaceSearchUi.Found -> if (search.places.isEmpty()) {
                Text(
                    stringResource(R.string.watch_weather_place_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("watch-weather-place-empty"),
                )
            } else {
                Text(stringResource(R.string.watch_weather_place_pick), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                search.places.forEachIndexed { index, place ->
                    SecondaryButton(
                        onClick = { onChoose(place); query = "" },
                        modifier = Modifier.fillMaxWidth().testTag("watch-weather-place-result-$index"),
                    ) { Text(place.label) }
                }
            }
        }
        if (saved != null) {
            QuietButton(onClick = onForget, modifier = Modifier.testTag("watch-weather-place-forget")) {
                Text(stringResource(R.string.watch_weather_place_forget))
            }
        }
    }
}

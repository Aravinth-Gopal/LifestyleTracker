package com.lifestyletracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.R
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.FoodFavourite
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import kotlinx.coroutines.launch

fun intakeDetail(i: Intake): String? = listOfNotNull(
    i.sizeMl?.let { "$it ml" }, i.portion, i.caffeineMgEstimate?.let { "about $it mg caffeine (estimate)" },
).joinToString(", ").ifEmpty { null }

/** One tap logs one drink of the usual size. */
@Composable
fun DrinkButtons() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        listOf(IntakeType.TEA to R.drawable.ic_tea, IntakeType.COFFEE to R.drawable.ic_coffee, IntakeType.WATER to R.drawable.ic_water).forEach { (type, icon) ->
            FilledTonalButton(onClick = { scope.launch { c.app.repo.logDrink(type) } }, modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                contentPadding = PaddingValues(4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(icon), null)
                    Text(type.name.lowercase().replaceFirstChar { it.uppercase() })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var portion by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Intake?>(null) }
    val favourites by remember { dao.favourites() }.collectAsStateWithLifecycle(emptyList())
    val common by remember { dao.commonFoods() }.collectAsStateWithLifecycle(emptyList())
    val recent by remember { dao.intakesBetween(System.currentTimeMillis() - 7 * 24 * 3_600_000L, Long.MAX_VALUE) }.collectAsStateWithLifecycle(emptyList())
    val stars = favourites.map { it.name }

    fun log(food: String, size: String?) = scope.launch {
        dao.save(Intake(at = System.currentTimeMillis(), type = IntakeType.FOOD, name = food, portion = size))
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Food and drinks", gear) }
        item { DrinkButtons() }
        item { Panel {
            Title("Add food")
            val chips = stars + common.filter { it !in stars }
            if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { f -> FilterChip(f in stars, { log(f, null) }, { Text(if (f in stars) "★ $f" else f) }, Modifier.heightIn(min = 48.dp)) }
            }
            OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("What did you have?") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedTextField(portion, { portion = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("How much? (optional)") }, singleLine = true)
            Button(enabled = name.isNotBlank(), onClick = { log(name.trim(), portion.trim().ifEmpty { null }); name = ""; portion = "" }) { Text("Add") }
        } }
        item { Text("Last 7 days", style = MaterialTheme.typography.titleLarge) }
        if (recent.isEmpty()) item { Quiet("Nothing logged yet.") }
        items(recent, key = { it.id }) { i ->
            Entry(i.at, i.name, listOfNotNull(dateAndClock(i.at), intakeDetail(i)).joinToString(" · ")) { editing = i }
        }
        item { Quiet("Caffeine figures are rough estimates: ${s.teaMg} mg per tea and ${s.coffeeMg} mg per coffee. Change them in Settings.") }
    }
    editing?.let { IntakeEditor(it) { editing = null } }
}

@Composable
fun IntakeEditor(i: Intake, close: () -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    val food = i.type == IntakeType.FOOD
    var at by remember { mutableStateOf(i.at) }
    var size by remember { mutableStateOf(if (food) i.portion.orEmpty() else i.sizeMl?.toString().orEmpty()) }
    var mg by remember { mutableStateOf(i.caffeineMgEstimate?.toString().orEmpty()) }
    val favourites by remember { dao.favourites() }.collectAsStateWithLifecycle(emptyList())
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    AlertDialog(
        onDismissRequest = close, title = { Text(i.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { pickDateTime(c, at) { at = it } }) { Text("Time: ${dateAndClock(at)}") }
                if (food) {
                    OutlinedTextField(size, { size = it.take(40) }, label = { Text("How much?") }, singleLine = true)
                    val star = FoodFavourite(i.name)
                    val isStar = star in favourites
                    TextButton(onClick = { scope.launch { if (isStar) dao.delete(star) else dao.save(star) } }) {
                        Text(if (isStar) "★ Remove from favourites" else "☆ Add to favourites")
                    }
                } else {
                    OutlinedTextField(size, { size = it.filter(Char::isDigit).take(4) }, label = { Text("Size in ml") }, singleLine = true, keyboardOptions = number)
                    if (i.type != IntakeType.WATER) OutlinedTextField(mg, { mg = it.filter(Char::isDigit).take(4) },
                        label = { Text("Caffeine in mg (estimate)") }, singleLine = true, keyboardOptions = number)
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                dao.save(if (food) i.copy(at = at, portion = size.trim().ifEmpty { null })
                    else i.copy(at = at, sizeMl = size.toIntOrNull(), caffeineMgEstimate = mg.toIntOrNull()))
                close()
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { scope.launch { dao.delete(i); close() } }) { Text("Delete") } },
    )
}

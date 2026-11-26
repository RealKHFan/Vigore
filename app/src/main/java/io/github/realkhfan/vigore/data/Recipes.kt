package io.github.realkhfan.vigore.data

import org.json.JSONArray
import org.json.JSONObject

/** Recipe maths and the text forms of ingredients (a logged recipe's copy, backups, shared files). */
object Recipes {
    /** The whole recipe's weight: the cooked weight if given, else what the ingredients weigh. */
    fun weight(r: Recipe, ingredients: List<Ingredient>) = r.cookedGrams ?: ingredients.sumOf { it.grams }

    /** What all ingredients together hold. */
    fun total(ingredients: List<Ingredient>): Nutrients = ingredients.fold(Nutrients.of()) { sum, i -> sum + i.per100.forAmount(i.grams) }

    fun per100(r: Recipe, ingredients: List<Ingredient>): Nutrients {
        val w = weight(r, ingredients)
        return if (w > 0) total(ingredients).times(100 / w) else Nutrients.of()
    }

    /** The recipe as something to log, in grams of the finished dish, with a serving when it has servings. */
    fun item(r: Recipe, ingredients: List<Ingredient>) =
        FoodItem(r.ref, r.name, Source.RECIPE, per100(r, ingredients), "g", r.servings?.let { weight(r, ingredients) / it })

    /** An ingredient made from a logged entry or a tray item, e.g. for "Create recipe". */
    fun ingredient(name: String, food: String, grams: Double, unit: String, per100: Nutrients, portion: Portion?) =
        Ingredient(0, 0, name, food, grams, unit, per100, portion?.name, portion?.grams)

    /** The copy of a recipe kept with each log entry of it. */
    fun parts(r: Recipe, ingredients: List<Ingredient>): String =
        JSONObject().put("weight", weight(r, ingredients)).put("items", JSONArray(ingredients.map { row(it) })).toString()

    /** The weight and ingredients of a logged recipe's copy, or null if it doesn't read. */
    fun decodeParts(text: String?): Pair<Double, List<Ingredient>>? = try {
        val o = JSONObject(text!!)
        val items = o.getJSONArray("items")
        val weight = o.getDouble("weight").also { require(it > 0 && it <= Nutrients.MAX) }
        weight to List(items.length()) { ingredient(items.getJSONArray(it), 0, it) }
    } catch (e: Exception) { // not JSON or a value out of range
        null
    }

    /** The entries that replace a logged recipe: its ingredients scaled to the amount eaten. Null if it has no copy. */
    fun explode(e: Entry): List<Entry>? = decodeParts(e.parts)?.let { (weight, ingredients) ->
        ingredients.map {
            Entry(
                day = e.day, minute = e.minute, name = it.name, food = it.food, grams = it.grams * e.grams / weight,
                unit = it.unit, per100 = it.per100, portion = it.portion, portionGrams = it.portionGrams, meal = e.meal,
            )
        }
    }

    /** [name, food, grams, unit, nutrients, portion, portion grams] */
    fun row(i: Ingredient) = JSONArray(listOf(i.name, i.food, i.grams, i.unit, i.per100.encode(), i.portion ?: JSONObject.NULL, i.portionGrams ?: JSONObject.NULL))

    /** An ingredient from [row]; throws if anything is missing or out of range. */
    fun ingredient(row: JSONArray, recipe: Long, pos: Int): Ingredient {
        val portion = if (row.isNull(5)) null else row.getString(5)
        val portionGrams = if (row.isNull(6)) null else row.getDouble(6)
        return Ingredient(recipe, pos, row.getString(0), row.getString(1), row.getDouble(2), row.getString(3), requireNotNull(Nutrients.decode(row.getString(4))), portion, portionGrams)
            .also { checkIngredient(it) }
    }

    fun checkIngredient(i: Ingredient) = require(
        i.name.length in 1..BackupFormat.NAME && i.food.length in 1..BackupFormat.NAME && i.grams > 0 && i.grams <= Nutrients.MAX &&
            i.unit in BackupFormat.UNITS && checkPortion(i.portion, i.portionGrams),
    )

    fun checkPortion(name: String?, grams: Double?) =
        (name == null && grams == null) || (name != null && name.length in 1..PORTION_NAME && grams != null && grams > 0 && grams <= Nutrients.MAX)

    const val PORTION_NAME = 40
}

/** A custom food or recipe in a file of its own, for sending to someone else who has Vigore. */
sealed interface Shared {
    data class Food(val food: CustomFood, val portions: List<Portion>) : Shared
    data class Dish(val recipe: Recipe, val ingredients: List<Ingredient>) : Shared
}

object ShareFormat {
    private const val FORMAT = 1
    private const val LIMIT = 256 * 1024

    fun encode(s: Shared): String {
        val o = JSONObject().put("app", "vigore").put("format", FORMAT)
        when (s) {
            is Shared.Food -> o.put("kind", "food").put("name", s.food.name).put("unit", s.food.unit).put("serving", s.food.serving ?: JSONObject.NULL)
                .put("barcode", s.food.barcode ?: JSONObject.NULL)
                .put("per100", s.food.per100.encode()).put("portions", JSONArray(s.portions.map { JSONArray(listOf(it.name, it.grams)) }))
            is Shared.Dish -> o.put("kind", "recipe").put("name", s.recipe.name).put("servings", s.recipe.servings ?: JSONObject.NULL)
                .put("cookedGrams", s.recipe.cookedGrams ?: JSONObject.NULL).put("notes", s.recipe.notes)
                .put("ingredients", JSONArray(s.ingredients.map { Recipes.row(localRefsDropped(it)) }))
        }
        return o.toString(1)
    }

    /** The food or recipe in a shared file, as new (id 0), or null if the file isn't one or anything is out of range. */
    fun decode(bytes: ByteArray?): Shared? = try {
        require(bytes!!.size <= LIMIT)
        val o = JSONObject(bytes.toString(Charsets.UTF_8))
        require(o.getString("app") == "vigore" && o.getInt("format") == FORMAT)
        val name = o.getString("name").trim().also { require(it.length in 1..BackupFormat.NAME) }
        fun optDouble(key: String) = if (o.isNull(key)) null else o.getDouble(key).also { require(it > 0 && it <= Nutrients.MAX) }
        when (o.getString("kind")) {
            "food" -> {
                val unit = o.getString("unit").also { require(it in BackupFormat.UNITS) }
                val per100 = requireNotNull(Nutrients.decode(o.getString("per100")))
                val portions = o.getJSONArray("portions").let { a ->
                    List(a.length()) { a.getJSONArray(it).let { r -> Portion("", r.getString(0), r.getDouble(1)) } }
                }.onEach { require(Recipes.checkPortion(it.name, it.grams)) }
                require(portions.size <= 50)
                val barcode = if (o.isNull("barcode")) null else o.getString("barcode").also { require(OpenFoodFacts.isBarcode(it)) }
                Shared.Food(CustomFood(0, name, unit, optDouble("serving"), per100, barcode), portions)
            }
            "recipe" -> {
                val notes = o.optString("notes").also { require(it.length <= NOTES) }
                val rows = o.getJSONArray("ingredients")
                require(rows.length() in 1..MAX_INGREDIENTS)
                val ingredients = List(rows.length()) { localRefsDropped(Recipes.ingredient(rows.getJSONArray(it), 0, it)) }
                Shared.Dish(Recipe(0, name, optDouble("servings"), optDouble("cookedGrams"), notes), ingredients)
            }
            else -> null
        }
    } catch (e: Exception) { // not JSON, wrong shape or a value out of range
        null
    }

    /** "custom:3" or "recipe:5" mean something else on another phone; BLS and USDA references stay. */
    private fun localRefsDropped(i: Ingredient) = if (i.food.startsWith("bls:") || i.food.startsWith("usda:")) i else i.copy(food = IMPORTED)

    const val IMPORTED = "imported"
    const val NOTES = 2000
    const val MAX_INGREDIENTS = 100
}

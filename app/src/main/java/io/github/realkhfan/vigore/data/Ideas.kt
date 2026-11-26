package io.github.realkhfan.vigore.data

import kotlin.math.abs
import kotlin.math.round

/** A meal of the day and its share of the day's targets when sizing ideas (my split, chosen 2026-11-26). */
enum class Meal(val label: String, val share: Double) {
    BREAKFAST("Breakfast", 0.25), LUNCH("Lunch", 0.35), DINNER("Dinner", 0.30), SNACK("Snack", 0.10);

    companion object {
        /** The meal for a time of day: breakfast 5–11, lunch 11–15, dinner 17–22, a snack otherwise. */
        fun at(minute: Int): Meal = when (minute) {
            in 300 until 660 -> BREAKFAST
            in 660 until 900 -> LUNCH
            in 1020 until 1320 -> DINNER
            else -> SNACK
        }

        fun named(name: String?): Meal? = entries.firstOrNull { it.label.equals(name?.trim(), ignoreCase = true) }
    }
}

/** Foods meal ideas can leave out. */
enum class LeaveOut(val label: String) { PORK("Pork"), MEAT_FISH("Meat and fish"), ANIMAL("All animal foods") }

/** A dish: its foods (built-in references) with grams before cooking for an ordinary portion, and how to make it. */
class Dish(val name: String, val meals: Set<Meal>, val parts: List<Pair<String, Double>>, val minutes: Int, val steps: List<String>)

/** A dish sized for a meal: its foods with grams, ready for the tray, and what they add up to. */
data class Idea(val dish: Dish, val parts: List<TrayItem>, val macros: Macros)

/**
 * Meal ideas: everyday dishes made of built-in foods (weights before cooking) with how to make them, sized to the
 * meal's share of the day's targets and sorted by how close their protein, fat and carbs come to that share. My own
 * list and steps; nothing is fetched. Salt, spices, herbs, lemon and vinegar aren't counted.
 */
object Ideas {
    private const val OATS = "bls:C133000"
    private const val SKYR = "bls:M710100"
    private const val BLUEBERRIES = "bls:F304100"
    private const val MILK = "bls:M111200"
    private const val QUARK = "bls:M713100"
    private const val BANANA = "bls:F503100"
    private const val HONEY = "bls:S120000"
    private const val EGG = "bls:E111100"
    private const val BREAD = "bls:B121000"
    private const val TOMATO = "bls:G561100"
    private const val MUESLI = "bls:C512600"
    private const val APPLE = "bls:F110100"
    private const val COTTAGE = "bls:M711100"
    private const val HAM = "bls:W424000"
    private const val CUCUMBER = "bls:G520100"
    private const val PEANUT_BUTTER = "bls:H880200"
    private const val YOGURT = "bls:M141200"
    private const val RASPBERRIES = "bls:F302100"
    private const val WALNUTS = "bls:H120100"
    private const val SOY_DRINK = "bls:H841400"
    private const val LINSEED = "bls:H410400"
    private const val LINSEED_OIL = "bls:Q160000"
    private const val TOFU = "bls:H861000"
    private const val RAPESEED_OIL = "bls:Q180000"
    private const val OLIVE_OIL = "bls:Q120000"
    private const val BUTTER = "bls:Q611000"
    private const val CHICKEN = "bls:V416100"
    private const val RICE = "bls:C352000"
    private const val BROWN_RICE = "bls:C351000"
    private const val BROCCOLI = "bls:G312100"
    private const val SALMON = "bls:T410100"
    private const val POTATOES = "bls:K110100"
    private const val GREEN_BEANS = "bls:G710100"
    private const val PASTA = "bls:E401000"
    private const val WHOLEMEAL_PASTA = "bls:E510000"
    private const val BEEF_MINCE = "bls:U010100"
    private const val CANNED_TOMATOES = "bls:G568900"
    private const val PARMESAN = "bls:M306400"
    private const val KIDNEY_BEANS = "bls:H742902"
    private const val PEPPER = "bls:G543100"
    private const val RED_LENTILS = "bls:H730000"
    private const val COCONUT_MILK = "bls:H154000"
    private const val SPINACH = "bls:G211100"
    private const val SOY_SAUCE = "bls:R143000"
    private const val TORTILLA = "bls:B783012"
    private const val TURKEY = "bls:V486100"
    private const val LETTUCE = "bls:G105100"
    private const val BEEF_RUMP = "bls:U284100"
    private const val POLLOCK = "bls:T207100"
    private const val PEAS_CARROTS = "bls:G992100"
    private const val CHICKPEAS = "bls:G770432"
    private const val QUINOA = "bls:C118000"
    private const val TUNA = "bls:T121902"
    private const val FETA = "bls:M012200"
    private const val PORK_SCHNITZEL = "bls:U541100"
    private const val SWEET_POTATO = "bls:K420100"
    private const val SWEETCORN = "bls:G570902"
    private const val ALMONDS = "bls:H210100"
    private const val RICE_CAKES = "bls:C532700"
    private const val HUMMUS = "bls:H960000"
    private const val CARROTS = "bls:G620100"
    private const val ONION = "bls:G480100"
    private const val ZUCCHINI = "bls:G582100"
    private const val TRAIL_MIX = "bls:H810000"
    private const val AVOCADO = "bls:F502100"

    private val PORK = setOf(HAM, PORK_SCHNITZEL)
    private val MEAT_FISH = PORK + setOf(CHICKEN, BEEF_MINCE, TURKEY, BEEF_RUMP, SALMON, POLLOCK, TUNA)
    private val ANIMAL = MEAT_FISH + setOf(SKYR, MILK, QUARK, HONEY, EGG, COTTAGE, YOGURT, BUTTER, PARMESAN, FETA)

    private val B = Meal.BREAKFAST
    private val L = Meal.LUNCH
    private val D = Meal.DINNER
    private val S = Meal.SNACK

    private fun dish(name: String, vararg meals: Meal, minutes: Int, steps: List<String>, parts: () -> List<Pair<String, Int>>) =
        Dish(name, meals.toSet(), parts().map { (r, g) -> r to g.toDouble() }, minutes, steps)

    val DISHES: List<Dish> = listOf(
        dish(
            "Overnight oats with skyr and blueberries", B, minutes = 5,
            steps = listOf(
                "Stir the oats, skyr and milk together in a jar or bowl.",
                "Cover and leave it in the fridge overnight, or at least 4 hours.",
                "Top with the blueberries before eating.",
            ),
        ) { listOf(OATS to 60, SKYR to 150, BLUEBERRIES to 100, MILK to 150) },
        dish(
            "Quark with banana and oats", B, S, minutes = 5,
            steps = listOf(
                "Stir the quark smooth, with a splash of water if it's thick.",
                "Slice the banana.",
                "Top the quark with the banana and oats, and drizzle the honey over it.",
            ),
        ) { listOf(QUARK to 250, BANANA to 120, OATS to 30, HONEY to 10) },
        dish(
            "Scrambled eggs on wholemeal bread", B, minutes = 10,
            steps = listOf(
                "Whisk the eggs with a pinch of salt and pepper.",
                "Heat the oil in a pan over medium-low heat, pour in the eggs and stir slowly until they're just set.",
                "Toast the bread if you like and slice the tomato.",
                "Serve the eggs on the bread with the tomato.",
            ),
        ) { listOf(EGG to 180, BREAD to 100, TOMATO to 100, RAPESEED_OIL to 5) },
        dish(
            "Muesli with milk and apple", B, minutes = 5,
            steps = listOf(
                "Grate or dice the apple.",
                "Put the muesli in a bowl, add the apple and pour the milk over it.",
                "Let it soak for a few minutes if you like it softer.",
            ),
        ) { listOf(MUESLI to 60, MILK to 250, APPLE to 120) },
        dish(
            "Wholemeal bread with cottage cheese and tomato", B, L, minutes = 5,
            steps = listOf(
                "Slice the tomato and season it with salt and pepper.",
                "Spread the cottage cheese on the bread.",
                "Top with the tomato slices.",
            ),
        ) { listOf(BREAD to 125, COTTAGE to 200, TOMATO to 150) },
        dish(
            "Wholemeal bread with ham and cucumber", B, L, minutes = 5,
            steps = listOf(
                "Spread the cottage cheese thinly on the bread.",
                "Add the ham and top with cucumber slices.",
            ),
        ) { listOf(BREAD to 125, HAM to 80, CUCUMBER to 100, COTTAGE to 50) },
        dish(
            "Porridge with peanut butter and banana", B, minutes = 10,
            steps = listOf(
                "Bring the oats and milk to a simmer in a small pot.",
                "Cook for 3–5 minutes, stirring, until creamy.",
                "Slice the banana onto the porridge and add the peanut butter on top.",
            ),
        ) { listOf(OATS to 70, MILK to 250, PEANUT_BUTTER to 15, BANANA to 100) },
        dish(
            "Yogurt with raspberries, oats and walnuts", B, S, minutes = 5,
            steps = listOf(
                "Put the yogurt in a bowl.",
                "Chop the walnuts roughly.",
                "Top the yogurt with the raspberries, oats and walnuts.",
            ),
        ) { listOf(YOGURT to 250, RASPBERRIES to 125, OATS to 30, WALNUTS to 20) },
        dish(
            "Oats with soya drink, berries and linseed", B, minutes = 10,
            steps = listOf(
                "Simmer the oats in the soya drink for 3–5 minutes, stirring, or soak them overnight in the fridge.",
                "Stir in the ground linseed.",
                "Top with the blueberries.",
            ),
        ) { listOf(OATS to 70, SOY_DRINK to 250, BLUEBERRIES to 100, LINSEED to 10) },
        dish(
            "Tofu scramble on wholemeal bread", B, L, minutes = 15,
            steps = listOf(
                "Crumble the tofu with your hands or a fork.",
                "Fry it in the oil over medium heat for 5 minutes; season with salt, pepper and a pinch of turmeric or paprika.",
                "Add the spinach and stir until it wilts.",
                "Serve on the bread with the tomato, sliced.",
            ),
        ) { listOf(TOFU to 200, BREAD to 100, TOMATO to 100, SPINACH to 50, RAPESEED_OIL to 5) },
        dish(
            "Chicken with rice and broccoli", L, D, minutes = 25,
            steps = listOf(
                "Cook the rice as the package says, about 12–15 minutes.",
                "Cut the chicken into strips and season it with salt, pepper and paprika.",
                "Fry the chicken in the oil over medium-high heat for 6–8 minutes, until cooked through.",
                "Steam or boil the broccoli florets for 4–5 minutes.",
                "Serve together; a splash of soy sauce or lemon goes well with it.",
            ),
        ) { listOf(CHICKEN to 180, RICE to 80, BROCCOLI to 200, RAPESEED_OIL to 10) },
        dish(
            "Salmon with potatoes and green beans", L, D, minutes = 30,
            steps = listOf(
                "Boil the potatoes in salted water for about 20 minutes, until tender.",
                "Season the salmon with salt, pepper and some lemon, and bake it at 200 °C for 12–15 minutes.",
                "Boil or steam the green beans for 6–8 minutes.",
                "Serve together.",
            ),
        ) { listOf(SALMON to 150, POTATOES to 300, GREEN_BEANS to 150) },
        dish(
            "Spaghetti bolognese", L, D, minutes = 30,
            steps = listOf(
                "Dice the onion and fry it with the mince over medium-high heat until browned, breaking the mince up.",
                "Add the tomatoes, season with salt, pepper and oregano, and simmer for 15 minutes.",
                "Meanwhile cook the spaghetti as the package says.",
                "Serve the sauce on the spaghetti with the parmesan grated over it.",
            ),
        ) { listOf(PASTA to 90, BEEF_MINCE to 120, CANNED_TOMATOES to 200, ONION to 50, PARMESAN to 10) },
        dish(
            "Chili con carne with rice", L, D, minutes = 35,
            steps = listOf(
                "Cook the rice as the package says.",
                "Brown the mince in a pot, add the pepper, diced, and fry for 3 more minutes.",
                "Add the tomatoes and the drained kidney beans; season with salt, pepper, cumin and chili, and simmer for 20 minutes.",
                "Serve the chili with the rice.",
            ),
        ) { listOf(BEEF_MINCE to 120, KIDNEY_BEANS to 120, CANNED_TOMATOES to 200, PEPPER to 100, RICE to 60) },
        dish(
            "Red lentil curry with rice", L, D, minutes = 30,
            steps = listOf(
                "Cook the rice as the package says.",
                "Rinse the lentils and simmer them with the tomatoes, the coconut milk and a cup of water for about 15 minutes, until soft.",
                "Season with curry powder, salt and a little garlic or ginger.",
                "Stir in the spinach until it wilts, and serve with the rice.",
            ),
        ) { listOf(RED_LENTILS to 70, COCONUT_MILK to 80, CANNED_TOMATOES to 150, SPINACH to 100, RICE to 60) },
        dish(
            "Tofu stir-fry with brown rice", L, D, minutes = 35,
            steps = listOf(
                "Cook the brown rice as the package says, about 25–30 minutes.",
                "Cut the tofu into cubes and fry it in the oil until golden, about 8 minutes; take it out of the pan.",
                "Stir-fry the pepper, sliced, and the broccoli florets for 4–5 minutes so they stay crisp.",
                "Put the tofu back, add the soy sauce, toss and serve with the rice.",
            ),
        ) { listOf(TOFU to 200, BROWN_RICE to 70, PEPPER to 150, BROCCOLI to 100, SOY_SAUCE to 15, RAPESEED_OIL to 10) },
        dish(
            "Turkey wraps", L, minutes = 15,
            steps = listOf(
                "Cut the turkey into strips, season it and fry it in a hot non-stick pan for 5–6 minutes.",
                "Season the yogurt with salt, pepper and herbs for a sauce.",
                "Fill the tortillas with lettuce, sliced tomato, the turkey and the sauce, and roll them up.",
            ),
        ) { listOf(TORTILLA to 120, TURKEY to 150, LETTUCE to 50, TOMATO to 100, YOGURT to 50) },
        dish(
            "Chicken salad with bread", L, minutes = 20,
            steps = listOf(
                "Season the chicken and fry it in a hot non-stick pan for 6–8 minutes, then slice it.",
                "Cut the lettuce, tomato and cucumber into a bowl.",
                "Dress them with the olive oil, some vinegar or lemon, salt and pepper.",
                "Top with the chicken and eat it with the bread.",
            ),
        ) { listOf(CHICKEN to 150, LETTUCE to 100, TOMATO to 100, CUCUMBER to 100, OLIVE_OIL to 10, BREAD to 60) },
        dish(
            "Rump steak with potatoes and salad", D, minutes = 30,
            steps = listOf(
                "Boil the potatoes for about 20 minutes, until tender.",
                "Take the steak out of the fridge 20 minutes before frying and season it with salt and pepper.",
                "Fry it in a very hot pan with a few drops of the oil for 2–4 minutes per side, then let it rest for 5 minutes.",
                "Dress the lettuce with the rest of the oil and a little vinegar, and serve.",
            ),
        ) { listOf(BEEF_RUMP to 180, POTATOES to 300, LETTUCE to 100, OLIVE_OIL to 10) },
        dish(
            "Pollock with rice, peas and carrots", L, D, minutes = 25,
            steps = listOf(
                "Cook the rice as the package says.",
                "Season the pollock with salt, pepper and lemon and fry it in the oil for 3–4 minutes per side.",
                "Cook the peas and carrots in a little water for about 5 minutes.",
                "Serve together.",
            ),
        ) { listOf(POLLOCK to 200, RICE to 70, PEAS_CARROTS to 150, RAPESEED_OIL to 5) },
        dish(
            "Chickpea and quinoa bowl", L, D, minutes = 20,
            steps = listOf(
                "Rinse the quinoa and cook it in twice its volume of water for about 15 minutes; let it cool a little.",
                "Drain and rinse the chickpeas.",
                "Dice the pepper and cucumber.",
                "Mix everything with the olive oil, lemon juice, salt and pepper.",
            ),
        ) { listOf(CHICKPEAS to 200, QUINOA to 60, PEPPER to 100, CUCUMBER to 100, OLIVE_OIL to 10) },
        dish(
            "Wholemeal pasta with tuna and tomato", L, D, minutes = 20,
            steps = listOf(
                "Cook the pasta as the package says.",
                "Dice the onion and soften it in a pan with a splash of water.",
                "Add the tomatoes, season with salt, pepper and oregano, and simmer for 10 minutes.",
                "Stir in the drained tuna for the last 2 minutes and serve on the pasta.",
            ),
        ) { listOf(WHOLEMEAL_PASTA to 90, TUNA to 120, CANNED_TOMATOES to 200, ONION to 50) },
        dish(
            "Vegetable omelette with bread", L, D, minutes = 15,
            steps = listOf(
                "Dice the pepper and fry it in a non-stick pan for 3 minutes, then add the spinach until it wilts.",
                "Whisk the eggs with salt and pepper and pour them over the vegetables.",
                "Crumble the feta on top, cover and cook over low heat for about 5 minutes, until set.",
                "Serve with the bread.",
            ),
        ) { listOf(EGG to 180, PEPPER to 100, SPINACH to 100, FETA to 30, BREAD to 60) },
        dish(
            "Pork schnitzel with potatoes and cucumber salad", D, minutes = 30,
            steps = listOf(
                "Boil the potatoes for about 20 minutes, until tender.",
                "Pound the schnitzel thin, season it with salt and pepper, and fry it in the oil for 2–3 minutes per side.",
                "Slice the cucumber thinly and dress it with vinegar, salt, pepper and dill.",
                "Serve together.",
            ),
        ) { listOf(PORK_SCHNITZEL to 160, POTATOES to 300, CUCUMBER to 150, RAPESEED_OIL to 10) },
        dish(
            "Potatoes with quark and linseed oil", L, D, minutes = 25,
            steps = listOf(
                "Boil the potatoes for 20–25 minutes, until tender.",
                "Stir the quark smooth with a splash of water, salt, pepper and chopped herbs or chives if you have them.",
                "Dice the cucumber.",
                "Serve the potatoes with the quark, the linseed oil drizzled over it, and the cucumber.",
            ),
        ) { listOf(POTATOES to 350, QUARK to 250, LINSEED_OIL to 10, CUCUMBER to 100) },
        dish(
            "Turkey with sweet potato and broccoli", L, D, minutes = 35,
            steps = listOf(
                "Cut the sweet potato into wedges, toss them with half the oil, salt and paprika, and bake at 200 °C for 25–30 minutes.",
                "Season the turkey and fry it in the rest of the oil for 4–5 minutes per side, until cooked through.",
                "Steam the broccoli for 4–5 minutes.",
                "Serve together.",
            ),
        ) { listOf(TURKEY to 180, SWEET_POTATO to 250, BROCCOLI to 150, RAPESEED_OIL to 10) },
        dish(
            "Bean chili with rice", L, D, minutes = 30,
            steps = listOf(
                "Cook the rice as the package says.",
                "Fry the pepper, diced, in a pot with a splash of water for 3 minutes.",
                "Add the tomatoes, the drained kidney beans and the sweetcorn; season with salt, cumin, paprika and chili, and simmer for 15 minutes.",
                "Serve with the rice.",
            ),
        ) { listOf(KIDNEY_BEANS to 200, SWEETCORN to 80, CANNED_TOMATOES to 200, PEPPER to 100, RICE to 60) },
        dish(
            "Wholemeal pasta with chicken and zucchini", L, D, minutes = 25,
            steps = listOf(
                "Cook the pasta as the package says.",
                "Cut the chicken into strips and fry it in the olive oil for 6 minutes.",
                "Add the zucchini, sliced, and fry for 4 more minutes; season with salt, pepper and garlic.",
                "Toss with the pasta and grate the parmesan over it.",
            ),
        ) { listOf(WHOLEMEAL_PASTA to 80, CHICKEN to 150, ZUCCHINI to 200, OLIVE_OIL to 10, PARMESAN to 10) },
        dish(
            "Salmon with spinach and feta", L, D, minutes = 20,
            steps = listOf(
                "Season the salmon and fry it in half the oil, skin side down, for 4 minutes; turn it and fry 3 more minutes.",
                "In the rest of the oil, wilt the spinach with a little garlic, salt and pepper.",
                "Crumble the feta over the spinach and serve with the salmon.",
            ),
        ) { listOf(SALMON to 180, SPINACH to 200, FETA to 30, OLIVE_OIL to 10) },
        dish(
            "Rump steak with green beans and butter", D, minutes = 20,
            steps = listOf(
                "Boil the green beans for 6–8 minutes and drain them.",
                "Season the steak and fry it in a very hot pan for 2–4 minutes per side; let it rest for 5 minutes.",
                "Toss the beans in the butter in the same pan with salt and pepper.",
            ),
        ) { listOf(BEEF_RUMP to 200, GREEN_BEANS to 250, BUTTER to 10) },
        dish(
            "Chicken pan with zucchini, pepper and avocado", L, D, minutes = 20,
            steps = listOf(
                "Cut the chicken into strips and fry it in the oil for 6 minutes.",
                "Add the zucchini and pepper, sliced, and fry for 5 more minutes; season with salt, pepper and paprika.",
                "Top with the avocado, sliced.",
            ),
        ) { listOf(CHICKEN to 180, ZUCCHINI to 200, PEPPER to 100, AVOCADO to 80, OLIVE_OIL to 10) },
        dish("Skyr with honey", S, minutes = 2, steps = listOf("Stir the skyr smooth and drizzle the honey over it.")) { listOf(SKYR to 250, HONEY to 10) },
        dish("Apple with peanut butter", S, minutes = 2, steps = listOf("Slice the apple and dip the slices in the peanut butter.")) { listOf(APPLE to 150, PEANUT_BUTTER to 20) },
        dish(
            "Cottage cheese with cucumber", S, minutes = 3,
            steps = listOf("Dice the cucumber and stir it into the cottage cheese with salt, pepper and chives if you have them."),
        ) { listOf(COTTAGE to 200, CUCUMBER to 150) },
        dish("Banana and almonds", S, minutes = 1, steps = listOf("Eat the banana with the almonds.")) { listOf(BANANA to 120, ALMONDS to 20) },
        dish(
            "Milk and quark shake", S, minutes = 3,
            steps = listOf("Blend the milk, quark and banana until smooth. Without a blender, mash the banana well and whisk everything together."),
        ) { listOf(MILK to 300, QUARK to 100, BANANA to 80) },
        dish(
            "Rice cakes with hummus and carrots", S, minutes = 5,
            steps = listOf("Spread the hummus on the rice cakes.", "Cut the carrots into sticks to eat with them."),
        ) { listOf(RICE_CAKES to 30, HUMMUS to 40, CARROTS to 150) },
        dish(
            "Boiled eggs with tomatoes", S, minutes = 12,
            steps = listOf("Boil the eggs for 8–10 minutes, cool them in cold water and peel them.", "Slice the tomatoes and season both with salt and pepper."),
        ) { listOf(EGG to 120, TOMATO to 150) },
        dish("Trail mix and an apple", S, minutes = 1, steps = listOf("Eat the trail mix with the apple.")) { listOf(TRAIL_MIX to 30, APPLE to 150) },
    )

    val refs: Set<String> get() = DISHES.flatMap { d -> d.parts.map { it.first } }.toSet()

    fun allowed(d: Dish, leaveOut: Set<LeaveOut>): Boolean = d.parts.none { (r, _) ->
        (LeaveOut.PORK in leaveOut && r in PORK) || (LeaveOut.MEAT_FISH in leaveOut && r in MEAT_FISH) || (LeaveOut.ANIMAL in leaveOut && r in ANIMAL)
    }

    /** Whole eggs (60 g each), everything else to 5 g. */
    private fun rounded(ref: String, g: Double) = if (ref == EGG) maxOf(60.0, round(g / 60) * 60) else maxOf(5.0, round(g / 5) * 5)

    /**
     * The dishes for [meal] without what's left out, each scaled to the meal's share of the day's [targets]
     * (0.5–2.5 times its ordinary portion), the closest to that share's protein, fat and carbs first; protein counts
     * double. Without targets, ordinary portions in list order. [foods] looks up a built-in food.
     */
    fun ideas(meal: Meal, targets: Macros?, leaveOut: Set<LeaveOut>, foods: (String) -> FoodItem?): List<Idea> {
        val want = targets?.let { Macros(it.kcal * meal.share, it.protein * meal.share, it.fat * meal.share, it.carbs * meal.share) }
        val all = DISHES.filter { meal in it.meals && allowed(it, leaveOut) }.mapNotNull { d ->
            val items = d.parts.map { (ref, g) -> (foods(ref) ?: return@mapNotNull null) to g }
            val base = items.sumOf { (f, g) -> f.macros.kcal * g / 100 }
            val scale = if (want == null || base <= 0) 1.0 else (want.kcal / base).coerceIn(0.5, 2.5)
            val parts = items.map { (f, g) -> TrayItem(f, rounded(f.ref, g * scale)) }
            Idea(d, parts, parts.fold(Macros.ZERO) { sum, t -> sum + Macros.of(t.item.per100.forAmount(t.grams)) })
        }
        return if (want == null) all else all.sortedBy { score(it.macros, want) }
    }

    private fun score(m: Macros, want: Macros) =
        2 * abs(m.protein - want.protein) / maxOf(want.protein, 5.0) + abs(m.fat - want.fat) / maxOf(want.fat, 10.0) +
            abs(m.carbs - want.carbs) / maxOf(want.carbs, 10.0) + abs(m.kcal - want.kcal) / maxOf(want.kcal, 100.0)
}

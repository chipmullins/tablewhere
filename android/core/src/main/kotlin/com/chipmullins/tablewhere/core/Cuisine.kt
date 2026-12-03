package com.chipmullins.tablewhere.core

/**
 * The cuisine chips on Discover. Apple Maps only knows broad categories, so each
 * filter becomes a search phrase ("Mexican restaurant").
 */
enum class CuisineFilter(val label: String) {
    ALL("All"), MEXICAN("Mexican"), JAPANESE("Japanese"), BBQ("BBQ"), ITALIAN("Italian"),
    PIZZA("Pizza"), BURGERS("Burgers"), CHINESE("Chinese"), THAI("Thai"), INDIAN("Indian"), CAFE("Café");

    /** Raw value, matching the Swift enum (used in saved settings). */
    val id: String get() = name.lowercase()

    /** The phrase sent to Apple Maps search. */
    val query: String
        get() = when (this) {
            ALL -> "restaurant"
            CAFE -> "cafe"
            BBQ -> "barbecue restaurant"
            else -> "$label restaurant"
        }

    internal val keywords: List<String>
        get() = when (this) {
            ALL -> emptyList()
            MEXICAN -> listOf("mexican", "taco", "tacos", "taqueria", "burrito", "cantina", "tex-mex", "chipotle", "qdoba", "moe's")
            JAPANESE -> listOf("japanese", "sushi", "ramen", "hibachi", "izakaya", "teriyaki", "udon")
            BBQ -> listOf("bbq", "barbecue", "smokehouse", "bar-b-q")
            ITALIAN -> listOf("italian", "trattoria", "ristorante", "osteria", "pasta", "olive garden", "fazoli's")
            PIZZA -> listOf("pizza", "pizzeria")
            BURGERS -> listOf("burger", "burgers")
            CHINESE -> listOf("chinese", "wok", "dumpling", "szechuan", "sichuan", "hunan", "panda express")
            THAI -> listOf("thai")
            INDIAN -> listOf("indian", "curry", "tandoor", "tandoori", "masala", "biryani")
            CAFE -> listOf("cafe", "café", "coffee", "espresso", "bakery", "starbucks")
        }

    /** True when a place looks like this cuisine (whole words only). ALL matches everything. */
    fun matches(name: String, category: String): Boolean {
        if (this == ALL) return true
        val haystack = " " + "$category $name".lowercase().replace("’", "'") + " "
        if (category.equals(label, ignoreCase = true)) return true
        return keywords.any { word ->
            Regex("(^|[^a-z])" + Regex.escape(word) + "([^a-z]|$)").containsMatchIn(haystack)
        }
    }

    companion object {
        val specific: List<CuisineFilter> get() = entries.filter { it != ALL }

        /** Most cuisines at once: each is a separate search, and Apple limits searches. */
        const val MAX_SELECTION = 4

        fun fromId(id: String): CuisineFilter? = entries.firstOrNull { it.id == id }

        fun ordered(selection: Set<CuisineFilter>): List<CuisineFilter> {
            val picked = specific.filter { it in selection }
            return picked.ifEmpty { listOf(ALL) }
        }

        /** "BBQ, Mexican", "BBQ, Mexican + 1 more", or "all". */
        fun summary(selection: Set<CuisineFilter>): String {
            val picked = specific.filter { it in selection }.map { it.label }
            return when (picked.size) {
                0 -> "all"
                1, 2 -> picked.joinToString(", ")
                else -> "${picked[0]}, ${picked[1]} + ${picked.size - 2} more"
            }
        }

        fun matches(selection: Set<CuisineFilter>, name: String, category: String): Boolean =
            selection.isEmpty() || selection.any { it.matches(name, category) }
    }
}

/** Dietary filter: narrows every search ("vegan Mexican restaurant"). */
enum class DietFilter(val id: String, val label: String, val searchPrefix: String) {
    NONE("none", "Any diet", ""),
    VEGETARIAN("vegetarian", "Vegetarian", "vegetarian "),
    VEGAN("vegan", "Vegan", "vegan "),
    GLUTEN_FREE("glutenFree", "Gluten-free", "gluten free ");

    fun query(cuisine: CuisineFilter): String = searchPrefix + cuisine.query

    companion object {
        val specific: List<DietFilter> get() = entries.filter { it != NONE }
        fun fromId(id: String?): DietFilter = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/** The small cuisine pictures shown on rows, guessed from category and name. */
enum class CuisineIcon {
    TACO, BURRITO, RAMEN, NOODLES, PIZZA, BURGER, SUSHI, CURRY, BBQ, STEAK,
    SEAFOOD, CHICKEN, SANDWICH, SALAD, BREAKFAST, COFFEE, BAKERY, DESSERT, BEER, WINE,
    GENERAL;

    /** Drawable name: R.drawable.cuisine_<name>. */
    val assetName: String get() = "cuisine-${name.lowercase()}"

    companion object {
        fun guess(name: String, category: String): CuisineIcon {
            val words = words(name)
            val fromName = fromName(words)
            val cat = normalize(category).trim()
            val fromCategory = fromCategory(cat)
            if (fromCategory != null) {
                if (fromCategory == SUSHI && fromName == RAMEN) return RAMEN
                return fromCategory
            }
            return fromName ?: GENERAL
        }

        private val categoryMap: Map<String, CuisineIcon> = mapOf(
            "mexican" to TACO, "tex-mex" to TACO, "taqueria" to TACO,
            "japanese" to SUSHI, "sushi" to SUSHI, "ramen" to RAMEN,
            "bbq" to BBQ, "barbecue" to BBQ,
            "italian" to PIZZA, "pizza" to PIZZA, "pizzeria" to PIZZA,
            "burgers" to BURGER, "burger" to BURGER,
            "chinese" to NOODLES, "thai" to NOODLES, "vietnamese" to NOODLES, "noodles" to NOODLES,
            "indian" to CURRY,
            "cafe" to COFFEE, "coffee" to COFFEE, "coffee shop" to COFFEE,
            "bakery" to BAKERY,
            "brewery" to BEER, "bar" to BEER, "pub" to BEER,
            "winery" to WINE, "wine bar" to WINE,
            "vegetarian" to SALAD, "vegan" to SALAD, "salad" to SALAD,
            "seafood" to SEAFOOD,
            "steakhouse" to STEAK, "steak" to STEAK,
            "chicken" to CHICKEN,
            "sandwiches" to SANDWICH, "deli" to SANDWICH,
            "breakfast" to BREAKFAST, "brunch" to BREAKFAST, "diner" to BREAKFAST,
            "dessert" to DESSERT, "ice cream" to DESSERT,
        )

        private fun fromCategory(cat: String): CuisineIcon? {
            if (cat.isEmpty() || cat == "restaurant" || cat == "restaurants" || cat == "food") return null
            categoryMap[cat]?.let { return it }
            for (w in words(cat)) categoryMap[w]?.let { return it }
            return null
        }

        private val nameRules: List<Pair<CuisineIcon, Set<String>>> = listOf(
            BURRITO to setOf("burrito", "burritos", "chipotle", "qdoba", "moes"),
            TACO to setOf("taco", "tacos", "taqueria", "cantina", "mexican", "mexicana", "mexicano", "cocina",
                "tortilleria", "jalisco", "guadalajara", "azteca", "aztec", "fiesta", "amigos", "hacienda",
                "cinco", "mayo", "texmex", "tex", "mex", "enchilada", "tamale", "tamales", "nacho", "nachos"),
            RAMEN to setOf("ramen"),
            SUSHI to setOf("sushi", "sake", "izakaya", "japanese", "japan", "kyoto", "tokyo", "osaka", "hibachi",
                "teppanyaki", "sakura", "sashimi", "maki", "nigiri", "yakitori", "teriyaki"),
            NOODLES to setOf("pho", "noodle", "noodles", "thai", "thailand", "bangkok", "siam", "wok", "dumpling",
                "dumplings", "chinese", "china", "shanghai", "beijing", "peking", "szechuan", "sichuan",
                "hunan", "canton", "cantonese", "mandarin", "panda", "asian", "asia", "vietnamese",
                "vietnam", "saigon", "hanoi", "mein", "lo", "udon", "pad", "bao", "hong", "kong"),
            PIZZA to setOf("pizza", "pizzas", "pizzeria", "italian", "italia", "italiano", "trattoria", "ristorante",
                "osteria", "pasta", "napoli", "roma", "sicilian", "calzone", "fazolis", "dominos", "papa",
                "marcos", "caesars", "sbarro"),
            BURGER to setOf("burger", "burgers", "hamburger", "hamburgers", "mcdonalds", "wendys", "culvers", "dq", "hotdog",
                "whataburger", "sonic", "checkers", "rallys", "hardees", "arbys", "shack", "drivein"),
            CURRY to setOf("curry", "masala", "tandoor", "tandoori", "india", "indian", "nepal", "nepali",
                "himalayan", "bombay", "mumbai", "delhi", "punjab", "punjabi", "taj", "biryani", "naan"),
            BBQ to setOf("bbq", "barbecue", "smokehouse", "smoke", "smokin", "smoked", "brisket", "ribs", "rib",
                "pit", "korean", "kbbq", "kalbi", "kangnam", "gangnam", "seoul", "bulgogi"),
            STEAK to setOf("steak", "steaks", "steakhouse", "chophouse", "prime", "longhorn", "outback", "texas"),
            SEAFOOD to setOf("fish", "oyster", "oysters", "crab", "seafood", "lobster", "shrimp", "crawfish",
                "catfish", "cajun", "boil", "clam", "clams", "poke", "captain"),
            CHICKEN to setOf("chicken", "wings", "wing", "chick", "kfc", "popeyes", "canes", "bojangles", "zaxbys",
                "wingstop", "fried", "rotisserie", "hen"),
            SANDWICH to setOf("deli", "sandwich", "sandwiches", "subs", "sub", "subway", "hoagie", "hoagies",
                "panini", "jimmy", "jersey", "potbelly", "firehouse", "quiznos", "cheesesteak"),
            SALAD to setOf("salad", "salads", "vegan", "greens", "vegetarian", "veggie", "plant", "bowl",
                "bowls", "mediterranean", "greek", "falafel", "gyro", "gyros"),
            BREAKFAST to setOf("breakfast", "pancake", "pancakes", "waffle", "waffles", "brunch", "diner", "egg",
                "eggs", "biscuit", "biscuits", "ihop", "omelet", "omelette", "griddle", "skillet"),
            DESSERT to setOf("creamery", "gelato", "dessert", "desserts", "sweets", "cupcake", "cupcakes", "yogurt",
                "froyo", "custard", "frozen", "candy", "chocolate", "cookie", "cookies", "boba", "dairy"),
            BAKERY to setOf("bakery", "bake", "bakehouse", "bread", "donut", "donuts", "doughnut", "doughnuts",
                "croissant", "bagel", "bagels", "pastry", "patisserie", "krispy", "kreme"),
            COFFEE to setOf("coffee", "espresso", "cafe", "roasters", "starbucks", "dunkin", "latte", "tea", "teahouse"),
            BEER to setOf("brew", "brewing", "brewery", "brewhouse", "taproom", "pub", "tavern", "bar", "alehouse",
                "saloon", "sports", "ale", "beer"),
            WINE to setOf("wine", "vino", "winery", "vineyard", "cellar"),
        )

        private val phraseRules: List<Triple<String, String, CuisineIcon>> = listOf(
            Triple("fast", "food", BURGER), Triple("ice", "cream", DESSERT), Triple("dim", "sum", NOODLES),
            Triple("lo", "mein", NOODLES), Triple("olive", "garden", PIZZA), Triple("waffle", "house", BREAKFAST),
            Triple("cracker", "barrel", BREAKFAST), Triple("first", "watch", BREAKFAST), Triple("five", "guys", BURGER),
            Triple("burger", "king", BURGER), Triple("taco", "bell", TACO), Triple("dairy", "queen", DESSERT),
            Triple("pizza", "hut", PIZZA), Triple("hot", "pot", NOODLES), Triple("red", "lobster", SEAFOOD),
            Triple("long", "john", SEAFOOD), Triple("jack", "box", BURGER), Triple("steak", "n", BURGER),
            Triple("hot", "dog", BURGER), Triple("hot", "dogs", BURGER),
        )

        private val weakWords = setOf("bowl", "bowls", "lo", "pad", "hong", "kong",
            "prime", "texas", "papa", "hen", "pit", "captain", "plant",
            "sports", "tex", "mex", "jersey", "jimmy", "firehouse",
            "dairy", "fried", "boil", "cellar", "smoke")

        private fun fromName(words: List<String>): CuisineIcon? {
            for (i in 0 until words.size - 1) {
                val a = words[i]; val b = words[i + 1]
                phraseRules.firstOrNull { it.first == a && it.second == b }?.let { return it.third }
            }
            val strong = words.toSet() - weakWords
            for ((icon, keys) in nameRules) if (strong.any { it in keys }) return icon
            val weak = words.toSet().intersect(weakWords)
            for ((icon, keys) in nameRules) if (weak.any { it in keys }) return icon
            if (FastFood.isFastFood(words.joinToString(" "))) return BURGER
            return null
        }

        private fun normalize(text: String): String = Text.fold(text).lowercase()

        /** Whole words; apostrophes dropped so "Joe's" stays one word. */
        private fun words(text: String): List<String> =
            normalize(text).replace("'", "").replace("’", "")
                .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    }
}

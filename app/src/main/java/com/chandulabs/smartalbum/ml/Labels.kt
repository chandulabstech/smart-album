package com.chandulabs.smartalbum.ml

// Generated from the web version label list.
class LabelGroup(val name: String, val tpl: String, val labels: List<String>, val single: Boolean, val k: Int, val min: Float)

val GROUPS = listOf(
    LabelGroup("setting", "a photo of {}", listOf("an indoor scene inside a room or building", "an outdoor scene outside with sky or street or nature"), true, 3, 0.15f),
    LabelGroup("scene", "a photo of {}", listOf("a beach", "a mountain", "a forest", "a city street", "a park", "a garden", "a kitchen", "a living room", "a bedroom", "a bathroom", "an office", "a restaurant", "a cafe", "a classroom", "a gym", "a swimming pool", "a stadium", "a road", "a lake", "a river", "a waterfall", "a desert", "a field", "a snowy landscape", "a temple", "a church", "a mosque", "a market", "an airport", "a train station", "a hospital", "a party venue", "a wedding venue", "a street at night", "a rooftop", "a car interior", "a shop", "a farm", "a island", "a sky with clouds"), false, 3, 0.15f),
    LabelGroup("subject", "a photo of {}", listOf("a person", "a group of people", "a baby", "a child", "a selfie", "a cat", "a dog", "a bird", "a horse", "a cow", "a fish", "an elephant", "a monkey", "a rabbit", "a butterfly", "an insect", "a flower", "a tree", "food", "a drink", "a car", "a motorcycle", "a bicycle", "a bus", "a truck", "a train", "an airplane", "a boat", "a building", "a bridge", "a landscape", "a sunset", "a sunrise", "the moon", "the night sky", "a document", "a screenshot", "a meme", "a poster", "a painting", "a toy", "a book", "a laptop", "a phone", "a television", "furniture", "a musical instrument", "a sports ball", "jewelry", "a clothing item", "a product", "a sculpture", "a statue", "fireworks"), false, 4, 0.1f),
    LabelGroup("animal", "a photo of {}", listOf("a cat", "a dog", "a bird", "a horse", "a cow", "a sheep", "a goat", "a fish", "an elephant", "a monkey", "a rabbit", "a lion", "a tiger", "a bear", "a deer", "a snake", "a turtle", "a butterfly", "a parrot", "a duck", "a chicken", "a camel", "no animal"), false, 2, 0.25f),
    LabelGroup("activity", "a photo of people {}", listOf("eating", "drinking", "cooking", "playing sports", "playing a game", "running", "swimming", "dancing", "singing", "walking", "sitting", "sleeping", "working on a computer", "studying", "reading", "travelling", "shopping", "celebrating", "posing for a photo", "laughing", "hugging", "praying", "exercising", "riding a bike", "driving", "hiking", "playing music", "taking a selfie", "standing", "doing nothing in particular"), false, 2, 0.2f),
    LabelGroup("food_type", "a photo of {}", listOf("pizza", "a burger", "rice", "biryani", "noodles", "pasta", "a salad", "a sandwich", "a cake", "ice cream", "fruit", "vegetables", "bread", "soup", "curry", "dosa", "idli", "sushi", "steak", "chicken", "a dessert", "chocolate", "coffee", "tea", "juice", "a snack", "a breakfast plate", "street food", "no food"), false, 2, 0.25f),
    LabelGroup("time_of_day", "a photo taken at {}", listOf("dawn", "morning", "midday", "afternoon", "golden hour", "sunset", "dusk", "night"), true, 3, 0.15f),
    LabelGroup("weather", "a photo in {} weather", listOf("sunny", "cloudy", "rainy", "foggy", "snowy", "stormy", "clear"), true, 3, 0.15f),
    LabelGroup("mood", "a photo with a {} mood", listOf("happy", "sad", "calm", "romantic", "energetic", "dramatic", "peaceful", "festive", "serious", "funny"), true, 3, 0.15f),
    LabelGroup("event", "a photo of {}", listOf("a birthday party", "a wedding", "a festival", "a concert", "a graduation", "a funeral", "a family gathering", "a business meeting", "a sports match", "a holiday trip", "a religious ceremony", "a protest", "a school event", "no special event"), false, 1, 0.3f),
    LabelGroup("style", "a {}", listOf("portrait photo", "close-up macro photo", "wide landscape photo", "aerial drone photo", "candid photo", "professional studio photo", "black and white photo", "blurry photo", "low light photo", "long exposure photo", "illustration", "cartoon", "screenshot", "scanned document", "collage", "selfie"), false, 2, 0.2f),
    LabelGroup("composition", "a photo with {}", listOf("a single main subject", "many subjects", "symmetry", "a plain background", "a busy background", "a shallow depth of field"), true, 3, 0.15f),
    LabelGroup("people_count", "a photo with {}", listOf("no people", "one person", "two people", "three to five people", "a crowd of people"), true, 3, 0.15f),
    LabelGroup("shot_type", "a photo showing {}", listOf("a face close-up", "upper body", "full body", "people far away", "no people"), true, 3, 0.15f),
    LabelGroup("season", "a photo that looks like {}", listOf("spring", "summer", "autumn", "winter", "monsoon"), true, 3, 0.15f),
    LabelGroup("vehicle", "a photo of {}", listOf("a car", "a motorcycle", "a bicycle", "a bus", "a truck", "an auto rickshaw", "a train", "an airplane", "a boat", "no vehicle"), false, 2, 0.25f),
    LabelGroup("landmark_type", "a photo of {}", listOf("a monument", "a skyscraper", "a historic building", "a temple", "a house", "an apartment block", "a bridge", "a tower", "no notable structure"), false, 1, 0.3f),
    LabelGroup("clothing", "a photo of a person wearing {}", listOf("a saree", "a suit", "a t-shirt", "a dress", "traditional clothes", "a uniform", "sportswear", "a jacket", "a hat", "glasses", "no person"), false, 2, 0.25f),
    LabelGroup("quality", "a {} photo", listOf("sharp high quality", "blurry", "overexposed", "underexposed", "noisy", "professional"), true, 3, 0.15f),
    LabelGroup("content_type", "this is {}", listOf("a regular photo", "a screenshot", "a document or receipt", "a meme", "an artwork", "a selfie", "a product photo", "a map"), true, 3, 0.15f),
    LabelGroup("temperature", "a photo with {} tones", listOf("warm", "cool", "neutral"), true, 3, 0.15f),
    LabelGroup("natural_element", "a photo featuring {}", listOf("water", "sky", "grass", "trees", "rocks", "sand", "snow", "fire", "flowers", "clouds", "none of these"), false, 3, 0.2f),
)

val COLOR_NAMES = listOf(
    Triple("red", intArrayOf(200, 30, 30), 0),
    Triple("orange", intArrayOf(240, 140, 30), 0),
    Triple("yellow", intArrayOf(240, 220, 40), 0),
    Triple("green", intArrayOf(50, 160, 60), 0),
    Triple("teal", intArrayOf(30, 150, 150), 0),
    Triple("blue", intArrayOf(40, 90, 200), 0),
    Triple("purple", intArrayOf(130, 60, 170), 0),
    Triple("pink", intArrayOf(240, 130, 180), 0),
    Triple("brown", intArrayOf(120, 80, 40), 0),
    Triple("white", intArrayOf(240, 240, 240), 0),
    Triple("gray", intArrayOf(128, 128, 128), 0),
    Triple("black", intArrayOf(15, 15, 15), 0),
    Triple("beige", intArrayOf(220, 200, 160), 0)
)

package gr.fletouris.stremioffline

/**
 * Editorial picks for themes that Cinemeta does not offer as genres. With a TMDB key, each theme is extended with
 * reality and documentary series tagged with its [keywords], most popular first.
 */
internal enum class FactualCatalog(
    val id: String, val label: String, val description: String, val titles: List<String>,
    val keywords: List<String> = emptyList(),
) {
    SCIENCE_NATURE("science-nature", "Science & nature", "Science, engineering and wildlife documentaries.", listOf(
        "tt0383126", // MythBusters
        "tt0835010", // How It's Made
        "tt12824750", // Secrets of the Whales
        "tt7651892", // One Strange Rock
        "tt2395695", // Cosmos: A Spacetime Odyssey
        "tt8676618", // Drain the Oceans
        "tt9253866", // Our Planet
        "tt2078690", // Brain Games
        "tt13891702", // America the Beautiful
        "tt13623992", // Welcome to Earth
        "tt9805678", // Frozen Planet II
        "tt27205918", // Chimp Empire
        "tt13919000", // A Real Bug's Life
        "tt27739990", // The Americas
    ), listOf("nature documentary", "wildlife", "ocean", "space exploration", "engineering")),
    CARS_RESTORATION("cars-restoration", "Cars & restoration", "Classic cars, custom builds and repairs.", listOf(
        "tt1549918", // Wheeler Dealers
        "tt3110590", // Car S.O.S.
        "tt2346169", // Fast N' Loud
        "tt0408409", // Overhaulin'
        "tt4574700", // Bitchin' Rides
        "tt5696762", // Iron Resurrection
        "tt2338096", // Counting Cars
        "tt9498102", // Rust Valley Restorers
        "tt3247786", // Restoration Garage
        "tt11058052", // Goblin Works Garage
        "tt3646104", // Full Custom Garage
        "tt6685272", // The Repair Shop
        "tt13405620", // Salvage Hunters: The Restorers
    ), listOf("car restoration", "classic car", "hot rod", "custom car", "auto mechanic", "restoration")),
    AUCTIONS_COLLECTIBLES("auctions-collectibles", "Auctions & collectibles", "Storage lockers, auctions, antiques and finds.", listOf(
        "tt1785123", // Storage Wars
        "tt1742340", // Auction Hunters
        "tt1883671", // Storage Hunters
        "tt2128828", // Baggage Battles
        "tt2738100", // Container Wars
        "tt1772447", // Auction Kings
        "tt2128211", // Storage Wars: Texas
        "tt3155428", // Storage Wars Canada
        "tt2611472", // Storage Wars: New York
        "tt1492088", // Pawn Stars
        "tt1596786", // American Pickers
        "tt2223298", // Salvage Hunters
    ), listOf("auction", "storage unit", "antique", "pawn shop", "collector", "picker")),
}

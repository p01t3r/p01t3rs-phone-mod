package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** MineFinder's question bank. Each pair answers the same 5, picked from the session id. */
final class MineFinderQuestions {
    /** A question, its 4 answers, and whether the answers are a scale (neighbours count as half a match). */
    record Q(String text, String[] options, boolean scale) {
    }

    private static final String[] BANK = {
            // "question|a|b|c|d" ; a trailing "|s" marks answers in order (a scale)
            "Favourite dimension?|Overworld|Nether|The End|Whichever has loot",
            "Best time of day?|Sunrise|Noon|Sunset|Midnight",
            "Your building style?|Medieval|Modern|Fantasy|A dirt hut",
            "First thing in a new world?|Punch a tree|Look around|Find a village|Dig straight down",
            "Favourite mob?|Wolf|Cat|Axolotl|Allay",
            "Favourite biome?|Forest|Desert|Snowy|Mushroom island",
            "How tidy are your chests?|Labelled and sorted|Mostly sorted|A few messy|Chaos|s",
            "Pick a tool to keep forever|Pickaxe|Sword|Axe|Fishing rod",
            "Creepers are...|Scary|Annoying|Kind of cute|Free gunpowder",
            "Your ideal base is...|In a mountain|Underwater|In the sky|In a big tree",
            "Mining or building?|All mining|Mostly mining|Mostly building|All building|s",
            "Best food?|Steak|Golden carrot|Cake|Sweet berries",
            "How brave are you in caves?|No torches needed|A few torches|Torches everywhere|I don't go in caves|s",
            "Favourite block colour?|Red|Blue|Green|Purple",
            "Pick a pet|Dog|Cat|Parrot|Horse",
            "Hardcore mode?|Love it|Sometimes|Once was enough|Never|s",
            "Redstone is...|My favourite thing|Fun sometimes|Confusing|Magic I avoid|s",
            "Best music disc?|Cat|Pigstep|Otherside|Relic",
            "Raid on a village?|Defend it|Watch from afar|Run away|What raid?",
            "Your armour of choice?|Netherite|Diamond|Iron|Leather, dyed",
            "Weekend plan?|Stay in and play|See friends|Go outside|Sleep in",
            "Morning or night person?|Early bird|Morning-ish|Evening-ish|Night owl|s",
            "Favourite season?|Spring|Summer|Autumn|Winter",
            "Pick a superpower|Flying|Invisibility|Teleporting|Time travel",
            "How do you like your music?|Loud|Medium|Quiet|Silence|s",
            "Best snack?|Chips|Chocolate|Fruit|Popcorn",
            "Cats or dogs?|Cats|Both|Neither|Dogs",
            "Planned or spontaneous?|Every detail planned|Rough plan|Go with the flow|Total surprise|s",
            "Pick a place to visit|Beach|Mountains|Big city|Countryside",
            "How competitive are you?|Must win|Like to win|Just for fun|Don't keep score|s",
            "Favourite way to travel in game?|Elytra|Horse|Boat on ice|Walking",
            "Your inventory right now?|Full|Half full|A few things|Empty|s",
            "Best villager trade?|Mending book|Emeralds for crops|Bread|I don't trade",
            "Pick a game mode|Survival|Creative|Adventure|Spectator",
            "Group or solo?|Always a group|Mostly group|Mostly solo|Always solo|s",
            "Rain in game is...|Cosy|Fine|Annoying|Great for fishing",
            "Favourite ore?|Diamond|Emerald|Gold|Copper",
            "How long are your sessions?|Under an hour|A few hours|All afternoon|Until sunrise|s",
            "Biggest fear in game?|Lava|Falling|The Warden|Losing my stuff",
            "Pick a weapon|Sword|Bow|Trident|Mace",
            "Do you name your pets?|Every one|Most|A few|Never|s",
            "Best enchant?|Mending|Fortune|Silk Touch|Looting",
            "How do you take notes?|Notebook|Phone|In my head|Signs in game",
            "Pick a drink|Water|Juice|Hot chocolate|Milk",
            "Texting style?|Long messages|Short messages|Emojis only|Voice notes",
            "Your favourite colour of wool?|White|Black|Pink|Lime",
            "When you lose a fight you...|Go straight back|Plan first|Get help|Give up the stuff|s",
            "Pick a block to build with|Stone bricks|Oak planks|Glass|Quartz",
            "How do you handle spoilers?|Love them|Don't mind|Rather not|Absolutely not|s",
            "Favourite structure to find?|Ancient city|Woodland mansion|Ocean monument|Trail ruins",
            "Pick a movie type|Comedy|Action|Animated|Mystery",
            "How loud are you on calls?|Very loud|Chatty|Quiet|Muted mostly|s",
            "Best way to spend coins?|Save them|Upgrade gear|Buy cosmetics|Give to friends",
            "Your favourite Nether mob?|Strider|Piglin|Ghast|Blaze",
            "First thing you'd build in a new base?|Storage room|Farm|Bed and furnace|A big tower",
            "How do you pick a skin?|Make my own|Edit one|Download one|Default all the way",
            "Pick a pizza topping|Cheese only|Pepperoni|Veggies|Pineapple",
            "How often do you redecorate?|All the time|Every few weeks|Rarely|Never|s",
            "Your farming style?|Huge automatic farms|A few farms|Small garden|I buy food",
            "Pick a sound|Rain on glass|Campfire crackle|Waves|Cat purring",
            "How do you answer messages?|Instantly|Within the hour|Later today|Days later|s",
            "Best sky feature?|Stars|Moon|Clouds|Sunset",
            "Pick a sport|Football|Basketball|Swimming|Esports",
            "Ideal team role?|Leader|Builder|Explorer|Cheerleader",
    };

    static final List<Q> ALL = parse();

    private MineFinderQuestions() {
    }

    private static List<Q> parse() {
        List<Q> out = new ArrayList<>();
        for (String line : BANK) {
            String[] p = line.split("\\|");
            out.add(new Q(p[0], new String[]{p[1], p[2], p[3], p[4]}, p.length > 5 && p[5].equals("s")));
        }
        return List.copyOf(out);
    }

    /** The 5 questions for a session; the same on both phones. */
    static List<Q> pick(String sessionId) {
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < ALL.size(); i++) idx.add(i);
        Collections.shuffle(idx, new Random(sessionId.hashCode() * 31L + 7));
        List<Q> out = new ArrayList<>(5);
        for (int i = 0; i < 5; i++) out.add(ALL.get(idx.get(i)));
        return out;
    }
}

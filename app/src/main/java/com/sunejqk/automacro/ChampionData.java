package com.sunejqk.automacro;

import java.util.Arrays;
import java.util.List;

/**
 * Tên tướng TFT phổ biến để chọn nhanh. Không gắn với một set cụ thể;
 * người chơi có thể thêm tên tướng của set đang chơi trong màn hình Auto Roll.
 */
public final class ChampionData {
    private ChampionData() {
    }

    public static final List<String> DEFAULTS = Arrays.asList(
            "Aatrox", "Ahri", "Akali", "Ashe", "Aurelion Sol", "Bard", "Bel'Veth",
            "Blitzcrank", "Braum", "Camille", "Caitlyn", "Cassiopeia", "Cho'Gath",
            "Corki", "Darius", "Diana", "Dr. Mundo", "Draven", "Ekko", "Elise",
            "Ezreal", "Fiddlesticks", "Fiora", "Fizz", "Galio", "Gangplank", "Garen",
            "Gnar", "Gragas", "Graves", "Gwen", "Hecarim", "Heimerdinger", "Illaoi",
            "Irelia", "Janna", "Jarvan IV", "Jax", "Jayce", "Jhin", "Jinx",
            "K'Sante", "Kai'Sa", "Kalista", "Karma", "Karthus", "Kassadin", "Katarina",
            "Kayle", "Kayn", "Kennen", "Kha'Zix", "Kindred", "Kog'Maw", "Lee Sin",
            "Leona", "Lillia", "Lissandra", "Lucian", "Lulu", "Lux", "Malphite",
            "Malzahar", "Maokai", "Master Yi", "Milio", "Miss Fortune", "Mordekaiser",
            "Morgana", "Nami", "Nasus", "Nautilus", "Neeko", "Nidalee", "Nocturne",
            "Nunu & Willump", "Olaf", "Orianna", "Ornn", "Poppy", "Pyke", "Qiyana",
            "Quinn", "Rakan", "Rammus", "Rek'Sai", "Rell", "Renekton", "Rengar",
            "Riven", "Rumble", "Ryze", "Samira", "Sejuani", "Senna", "Seraphine",
            "Sett", "Shaco", "Shen", "Shyvana", "Singed", "Sion", "Sivir", "Skarner",
            "Sona", "Soraka", "Swain", "Sylas", "Tahm Kench", "Taliyah", "Taric",
            "Teemo", "Thresh", "Tristana", "Trundle", "Tryndamere", "Twisted Fate",
            "Udyr", "Urgot", "Varus", "Vayne", "Veigar", "Vel'Koz", "Vex", "Vi",
            "Viego", "Vladimir", "Volibear", "Warwick", "Wukong", "Xayah", "Yasuo",
            "Yone", "Yorick", "Yuumi", "Zac", "Zed", "Zeri", "Ziggs", "Zilean",
            "Zoe", "Zyra"
    );
}
package net.veloclient.velo.client.lyrics;

import java.util.List;

/**
 * Checks the lyrics romanizer (Romanizer.java) against real lyric lines - no Minecraft or Gradle needed:
 *
 * <pre>
 *   tools/lyrics/check.sh
 * </pre>
 *
 * Expected values follow published romanizations where one exists (Bollywood lyric sites, K-pop / J-pop romanized
 * lyrics, common Russian / Greek transliteration), so the check is not just the code's own output.
 */
public final class RomanizerCheck {

	private static int failed;
	private static int passed;

	public static void main(String[] args) {
		// Hindi (Devanagari) - Tum Hi Ho, Channa Mereya, Kal Ho Naa Ho, Tujhe Dekha To
		eq("हम तेरे बिन अब रह नहीं सकते", "Hum tere bin ab reh nahi sakte");
		eq("तुम ही हो, अब तुम ही हो", "Tum hi ho, ab tum hi ho");
		eq("ज़िन्दगी अब तुम ही हो", "Zindagi ab tum hi ho");
		eq("चैन भी, मेरा दर्द भी", "Chain bhi, mera dard bhi");
		eq("अच्छा चलता हूँ, दुआओं में याद रखना", "Achchha chalta hoon, duaon mein yaad rakhna");
		eq("हर घड़ी बदल रही है रूप ज़िन्दगी", "Har ghadi badal rahi hai roop zindagi");
		eq("मेरा दिल भी कितना पागल है", "Mera dil bhi kitna pagal hai");
		eq("प्यार कभी कम न हो", "Pyaar kabhi kam na ho");
		eq("आँखें", "Aankhein");
		eq("धड़कन", "Dhadkan");
		eq("समझना", "Samajhna");
		eq("कहना", "Kehna");
		eq("दीवाना", "Deewana");
		eq("ज्ञान", "Gyaan");
		// Marathi
		eq("मला वेड लागले प्रेमाचे", "Mala ved lagle premache");
		// Bengali - Ami Tomake Bhalobashi, Amar Sonar Bangla
		eq("আমি তোমাকে ভালোবাসি", "Ami tomake bhalobashi");
		eq("আমার সোনার বাংলা", "Amar shonar bangla");
		// Gurmukhi (Punjabi)
		eq("ਤੇਰੇ ਬਿਨਾ ਮੈਂ ਕੀ ਕਰਾਂ", "Tere bina main ki karaan");
		eq("ਦਿਲ ਨੂੰ", "Dil nu");
		eq("ਮੈਨੂੰ ਪਿਆਰ ਹੋ ਗਿਆ", "Mainu piyaar ho giya");
		// Gujarati
		eq("તારી આંખ નો અફીણી", "Tari aankh no afeeni");
		// Tamil - Kannaana Kanney, Why This Kolaveri
		eq("கண்ணான கண்ணே", "Kannaana kanne");
		eq("வாழ்க்கை", "Vaazhkkai");
		// Telugu - Samajavaragamana
		eq("నిన్ను చూడగానే", "Ninnu choodagaane");
		eq("ప్రేమ", "Prema");
		// Kannada
		eq("ನನ್ನ ಪ್ರೀತಿ", "Nanna preeti");
		// Malayalam
		eq("എന്റെ ഖൽബിലെ", "Ente khalbile");
		// Russian - Kino, Zemfira
		eq("Я тебя люблю", "Ya tebya lyublyu");
		eq("Группа крови на рукаве", "Gruppa krovi na rukave");
		eq("Хочешь, я убью соседей", "Khochesh, ya ubyu sosedey");
		eq("ЩАСТЬЕ", "SHCHASTE");
		// Ukrainian
		eq("Червона рута", "Chervona ruta");
		eq("Ой у лузі червона калина", "Oy u luzi chervona kalyna");
		eq("Привіт, мій друже, я тут", "Pryvit, miy druzhe, ya tut");
		// Serbian
		eq("Ђурђевдан је", "Djurdjevdan je");
		// Greek
		eq("Σ' αγαπώ", "S' agapo");
		eq("Αγάπη μου", "Agapi mou");
		eq("Μπορεί να είναι αργά", "Borei na einai arga");
		eq("Ψυχή μου", "Psychi mou");
		// Arabic (unvocalized + vocalized)
		eq("حبيبي يا نور العين", "Habibi ya nur al-ayn");
		eq("قلبي", "Qalbi");
		eq("الله", "Allah");
		eq("سَلَامٌ", "Salamun");
		// Persian
		eq("دوست دارم", "Doost daram");
		song(List.of("تو را می‌خواهم"), List.of("To ra mikhahm"));
		// Urdu
		eq("دل دیاں گلاں", "Dil diyan galan");
		eq("میں تم سے پیار کرتا ہوں", "Mein tum se piyar karta hoon");
		// Hebrew (unvocalized + vocalized)
		eq("שלום", "Shalom");
		eq("אני אוהב אותך", "Ani ohv otch");
		eq("שָׁלוֹם", "Shalom");
		// Korean - BTS, IU, Psy
		eq("사랑해", "Saranghae");
		eq("보고 싶어", "Bogo sipeo");
		eq("감사합니다", "Gamsahamnida");
		eq("오빤 강남스타일", "Oppan gangnamseutail");
		eq("같이 가자", "Gachi gaja");
		eq("좋아해", "Joahae");
		eq("축하해", "Chukhahae");
		eq("너를 사랑해 I love you", "Neoreul saranghae I love you");
		eq("ㅋㅋ", "");
		// Japanese kana (Hepburn) + kanji lines stay
		eq("ありがとう", "Arigatou");
		eq("ちょっと まって", "Chotto matte");
		eq("きゃりーぱみゅぱみゅ", "Kyariipamyupamyu");
		eq("コーヒー", "Koohii");
		eq("パーティー", "Paatii");
		eq("わたしは あなたが すき", "Watashi wa anataga suki");
		song(List.of("さよなら", "君の名は"), List.of("Sayonara", "君の名は"));
		truth(Romanizer.kanjiLeft(List.of("さよなら", "君の名は")), "kanjiLeft: Japanese song with kanji");
		truth(!Romanizer.kanjiLeft(List.of("我爱你", "月亮代表我的心")), "kanjiLeft: Chinese song is not Japanese");
		truth(Romanizer.looksRomaji(List.of("Yume naraba dore hodo yokatta deshou", "Imada ni anata no koto wo yume ni miru",
				"Wasureta mono wo tori ni kaeru you ni", "Furubita omoide no hokori wo harau", "Modoranai shiawase ga aru koto wo")),
				"looksRomaji: Lemon romaji");
		truth(!Romanizer.looksRomaji(List.of("I wish this was only a dream, how good would that be", "Even now I still dream about you",
				"As if going back to get something I forgot", "I dust off the old memories")), "looksRomaji: English translation");
		// Chinese (pinyin, no tones) - Jay Chou, Teresa Teng
		eq("我爱你", "Wo ai ni");
		eq("月亮代表我的心", "Yue liang dai biao wo de xin");
		eq("你问我爱你有多深", "Ni wen wo ai ni you duo shen");
		eq("我们一起长大", "Wo men yi qi zhang da");
		eq("聽媽媽的話", "Ting ma ma de hua");
		eq("我爱你baby，你知道吗？", "Wo ai ni baby, ni zhi dao ma?");
		// mixed / untouched
		eq("I love you", "I love you");
		eq("Corazón, mi amor", "Corazón, mi amor");
		eq("", "");
		eq("Baby तुम ही हो", "Baby tum hi ho");

		System.out.println(passed + " passed, " + failed + " failed");
		if (failed > 0) {
			System.exit(1);
		}
	}

	private static void eq(String in, String want) {
		check(in, Romanizer.line(in), want);
	}

	private static void truth(boolean ok, String what) {
		check(what, ok ? "true" : "false", "true");
	}

	private static void song(List<String> in, List<String> want) {
		List<String> got = Romanizer.song(in);
		for (int i = 0; i < in.size(); i++) {
			check(in.get(i), got.get(i), want.get(i));
		}
	}

	private static void check(String in, String got, String want) {
		if (got.equals(want)) {
			passed++;
			System.out.println("ok    " + in + "  ->  " + got);
		} else {
			failed++;
			System.out.println("FAIL  " + in + "  ->  " + got + "   (want: " + want + ")");
		}
	}
}

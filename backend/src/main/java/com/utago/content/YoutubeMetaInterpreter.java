package com.utago.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utago.ai.AnthropicClient;
import com.utago.common.Lang;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 유튜브 영상 제목/채널명(oEmbed)에서 "곡명 / 아티스트 / 가사 언어"를 알아내는 곳.
 *
 * 1) 규칙 기반(heuristic): 장식어((Official MV), [MV], 가사 등) 제거, "아티스트 - 제목" 분리,
 *    "가사"/"Lyrics" 같은 가사 채널명은 아티스트로 쓰지 않음, 글자 종류로 원어 추측.
 * 2) AI 보정: Claude API 키가 있으면 같은 정보를 Claude에게 정리시켜 규칙 결과를 덮어쓴다.
 *    실패/키 없음이면 규칙 결과를 그대로 쓴다. 어차피 사용자가 등록 화면에서 눈으로 확인하고
 *    고칠 수 있는 "제안"이라 틀려도 치명적이지 않다.
 */
@Component
public class YoutubeMetaInterpreter {

    private static final Logger log = LoggerFactory.getLogger(YoutubeMetaInterpreter.class);

    public record Interpretation(String title, String artist, Lang lang) {}

    // 제목 끝/중간에 붙는 장식 괄호: (Official MV), [MV], 【歌詞】, (가사) 등. 키워드가 들어 있는 괄호만 지운다
    // — "(AKMU)"처럼 아티스트 표기 괄호는 키워드가 없어서 남는다.
    private static final Pattern DECORATION = Pattern.compile(
            "[\\(\\[【『「（][^\\)\\]】』」）]*(official|m/?v|music\\s*video|lyrics?|lyric\\s*video|audio|visualizer|"
                    + "가사|歌詞|歌词)[^\\)\\]】』」）]*[\\)\\]】』」）]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DASH = Pattern.compile("\\s+[-–—―‐‑−]\\s+");
    private static final Pattern GENERIC_CHANNEL = Pattern.compile(
            "(?i)^(.*\\blyrics?\\b.*|.*가사.*|.*歌詞.*|.*歌词.*|.*lyric\\s*video.*|various artists)$");

    private final AnthropicClient anthropicClient;
    private final ObjectMapper objectMapper;

    public YoutubeMetaInterpreter(AnthropicClient anthropicClient, ObjectMapper objectMapper) {
        this.anthropicClient = anthropicClient;
        this.objectMapper = objectMapper;
    }

    public Interpretation interpret(String videoTitle, String channelName) {
        Interpretation base = heuristic(videoTitle, channelName);
        if (!anthropicClient.isConfigured()) {
            return base;
        }
        Interpretation ai = askClaude(videoTitle, channelName);
        if (ai == null) {
            return base;
        }
        return new Interpretation(
                firstNonBlank(ai.title(), base.title()),
                firstNonBlank(ai.artist(), base.artist()),
                ai.lang() != null ? ai.lang() : base.lang());
    }

    // ---------------- 규칙 기반 ----------------

    Interpretation heuristic(String videoTitle, String channelName) {
        String cleaned = DECORATION.matcher(videoTitle == null ? "" : videoTitle).replaceAll(" ")
                .replaceAll("\\s{2,}", " ").trim();
        String title = cleaned;
        String artist = null;

        String[] dashParts = DASH.split(cleaned, 2);
        if (dashParts.length == 2 && !dashParts[0].isBlank() && !dashParts[1].isBlank()) {
            // 유튜브 관례상 "아티스트 - 제목" 순서가 가장 흔하다
            artist = dashParts[0].trim();
            title = dashParts[1].trim();
        } else {
            int slashIdx = cleaned.indexOf(" / ");
            if (slashIdx > 0) {
                String left = cleaned.substring(0, slashIdx).trim();
                String right = cleaned.substring(slashIdx + 3).split("[:：]")[0].trim();
                if (!left.isBlank() && !right.isBlank()) {
                    title = left;
                    artist = right;
                }
            }
        }

        if (artist == null && channelName != null) {
            String ch = channelName.replaceAll("(?i)\\s*-\\s*Topic$", "")
                    .replaceAll("(?i)\\s*Official.*$", "")
                    .trim();
            // "가사", "Lyrics" 같은 가사 전문 채널 이름은 아티스트가 아니다
            if (!ch.isBlank() && !GENERIC_CHANNEL.matcher(ch).matches()) {
                artist = ch;
            }
        }
        return new Interpretation(title, artist, detectLang(title + " " + (artist == null ? "" : artist)));
    }

    /** 글자 종류로 가사 언어 추측. 가나가 있으면 일본어, 한글만 있으면 한국어, 그 외(영문뿐 등)는 null(판단 보류). */
    static Lang detectLang(String text) {
        int hangul = 0;
        int kana = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0xAC00 && c <= 0xD7A3) hangul++;
            else if ((c >= 0x3040 && c <= 0x30FF) || (c >= 0x31F0 && c <= 0x31FF)) kana++;
        }
        if (kana > 0) return Lang.JA;
        if (hangul > 0) return Lang.KO;
        return null;
    }

    // ---------------- AI 보정 ----------------

    private Interpretation askClaude(String videoTitle, String channelName) {
        String prompt = "다음은 유튜브 노래 영상의 제목과 채널명이다. 곡명(title), 아티스트(artist), 가사 언어(lang)를 알아내라.\n"
                + "규칙:\n"
                + "- 제목의 장식어((Official MV), [MV], (Lyrics), 가사, 歌詞, M/V, 4K 등)는 곡명에서 뺀다.\n"
                + "- 채널명이 '가사', 'Lyrics'처럼 가사만 올리는 일반 채널이면 아티스트로 쓰지 말고 제목에서 찾는다.\n"
                + "- 곡명과 아티스트는 원어 표기 그대로 쓴다(번역/로마자 변환 금지). 아티스트 뒤 괄호 표기(예: (AKMU))는 유지해도 된다.\n"
                + "- lang은 노래 가사의 언어로 KO, JA, EN 중 하나.\n"
                + "- 확신이 없으면 그 값은 빈 문자열(\"\")로 둔다. 추측으로 지어내지 않는다.\n"
                + "- 설명 없이 JSON 객체 하나만 출력한다. 예: {\"title\":\"\",\"artist\":\"\",\"lang\":\"KO\"}\n\n"
                + "영상 제목: " + videoTitle + "\n채널명: " + (channelName == null ? "" : channelName) + "\n";
        try {
            Optional<String> raw = anthropicClient.complete(prompt, 300);
            if (raw.isEmpty()) return null;
            String text = raw.get();
            int s = text.indexOf('{');
            int e = text.lastIndexOf('}');
            if (s < 0 || e <= s) return null;
            JsonNode node = objectMapper.readTree(text.substring(s, e + 1));
            Lang lang = null;
            String l = node.path("lang").asText("").trim().toUpperCase();
            if (!l.isEmpty()) {
                try {
                    lang = Lang.valueOf(l);
                } catch (IllegalArgumentException ignored) {
                    // 모르는 값이면 무시(규칙 기반 추측으로 대체)
                }
            }
            return new Interpretation(node.path("title").asText("").trim(), node.path("artist").asText("").trim(), lang);
        } catch (Exception ex) {
            log.warn("[YoutubeMetaInterpreter] AI 해석 실패 — 규칙 기반 결과를 사용합니다.", ex);
            return null;
        }
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }
}

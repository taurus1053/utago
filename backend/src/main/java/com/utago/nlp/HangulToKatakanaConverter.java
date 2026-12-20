package com.utago.nlp;

import org.springframework.stereotype.Component;

/**
 * 한글을 가타카나 발음 표기로 바꾸는 규칙 기반 변환기 — KanaToHangulConverter의 반대 방향.
 * 일본어 화자가 "이 한국어 가사가 대략 어떻게 들리는지" 보는 발음 가이드가 목적이라
 * 완벽한 표기법이 아니라 일본어 학습 자료의 흔한 표기를 따른다(AI 호출 없음).
 *
 * 처리하는 발음 규칙(핵심만):
 *  - 연음: 받침 뒤에 초성 ㅇ이 오면 받침이 다음 음절로 넘어간다(먹어 → モゴ).
 *  - ㅎ 받침 + 모음: ㅎ은 소리가 나지 않는다.
 *  - 겹받침: 모음 앞에서는 둘 다 살리고, 그 외에는 대표음 하나만 남긴다.
 *  - 비음화: ㄱ/ㅂ/ㄷ 받침 + ㄴ/ㅁ → ン/ム (국물 → クンムル), ㄴ + ㄹ → ㄹㄹ (신라 → シルラ).
 *  - 유성음화: 단어 안에서 모음/ㄴㅁㅇㄹ 뒤의 ㄱㄷㅂㅈ은 탁음(ガダバジャ행)으로 적는다.
 *  - 받침: ㄱㄷㅂ은 뒤에 장애음이 오면 ッ, 그 외엔 ク/プ. ㄴㅇ→ン, ㅁ→ム, ㄹ→ル.
 * 한글이 아닌 문자는 그대로 통과시킨다.
 */
@Component
public class HangulToKatakanaConverter {

    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String[] JONG = {"", "ㄱ", "ㄲ", "ㄳ", "ㄴ", "ㄵ", "ㄶ", "ㄷ", "ㄹ", "ㄺ", "ㄻ", "ㄼ",
            "ㄽ", "ㄾ", "ㄿ", "ㅀ", "ㅁ", "ㅂ", "ㅄ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"};

    // 모음 슬롯: 0 a, 1 i, 2 u, 3 e, 4 o, 5 ya, 6 yu, 7 yo, 8 ye
    // 초성별 [무성 행, 유성 행(없으면 null)]
    private static final String[][] ROWS = {
            /* ㄱ */ {"カ,キ,ク,ケ,コ,キャ,キュ,キョ,キェ", "ガ,ギ,グ,ゲ,ゴ,ギャ,ギュ,ギョ,ギェ"},
            /* ㄲ */ {"カ,キ,ク,ケ,コ,キャ,キュ,キョ,キェ", null},
            /* ㄴ */ {"ナ,ニ,ヌ,ネ,ノ,ニャ,ニュ,ニョ,ニェ", null},
            /* ㄷ */ {"タ,ティ,トゥ,テ,ト,ティャ,ティュ,ティョ,ティェ", "ダ,ディ,ドゥ,デ,ド,ディャ,ディュ,ディョ,ディェ"},
            /* ㄸ */ {"タ,ティ,トゥ,テ,ト,ティャ,ティュ,ティョ,ティェ", null},
            /* ㄹ */ {"ラ,リ,ル,レ,ロ,リャ,リュ,リョ,リェ", null},
            /* ㅁ */ {"マ,ミ,ム,メ,モ,ミャ,ミュ,ミョ,ミェ", null},
            /* ㅂ */ {"パ,ピ,プ,ペ,ポ,ピャ,ピュ,ピョ,ピェ", "バ,ビ,ブ,ベ,ボ,ビャ,ビュ,ビョ,ビェ"},
            /* ㅃ */ {"パ,ピ,プ,ペ,ポ,ピャ,ピュ,ピョ,ピェ", null},
            /* ㅅ */ {"サ,シ,ス,セ,ソ,シャ,シュ,ショ,シェ", null},
            /* ㅆ */ {"サ,シ,ス,セ,ソ,シャ,シュ,ショ,シェ", null},
            /* ㅇ */ {"ア,イ,ウ,エ,オ,ヤ,ユ,ヨ,イェ", null},
            /* ㅈ */ {"チャ,チ,チュ,チェ,チョ,チャ,チュ,チョ,チェ", "ジャ,ジ,ジュ,ジェ,ジョ,ジャ,ジュ,ジョ,ジェ"},
            /* ㅉ */ {"チャ,チ,チュ,チェ,チョ,チャ,チュ,チョ,チェ", null},
            /* ㅊ */ {"チャ,チ,チュ,チェ,チョ,チャ,チュ,チョ,チェ", null},
            /* ㅋ */ {"カ,キ,ク,ケ,コ,キャ,キュ,キョ,キェ", null},
            /* ㅌ */ {"タ,ティ,トゥ,テ,ト,ティャ,ティュ,ティョ,ティェ", null},
            /* ㅍ */ {"パ,ピ,プ,ペ,ポ,ピャ,ピュ,ピョ,ピェ", null},
            /* ㅎ */ {"ハ,ヒ,フ,ヘ,ホ,ヒャ,ヒュ,ヒョ,ヒェ", null},
    };

    /** 중성 → [슬롯, 반모음 보정]. 슬롯 -1이면 w계열(아래 별도 처리). */
    private static final int[] JUNG_SLOT = {
            0, 3, 5, 8, 4, 3, 7, 8, 4, -1, -1, -1, 7, 2, -1, -1, -1, 6, 2, -1, 1};
    //  ㅏ ㅐ ㅑ ㅒ ㅓ ㅔ ㅕ ㅖ ㅗ ㅘ ㅙ ㅚ ㅛ ㅜ ㅝ ㅞ ㅟ ㅠ ㅡ ㅢ ㅣ
    private static final int JUNG_WA = 9, JUNG_WAE = 10, JUNG_OE = 11, JUNG_WO = 14, JUNG_WE = 15,
            JUNG_WI = 16, JUNG_UI = 19;

    private static final int CHO_IEUNG = 11;

    /** 음절 하나를 분해한 결과(연음/비음화 처리 중 초성·받침을 바꿔 끼우기 위해 가변). */
    private static final class Syl {
        int cho;
        int jung;
        String jong; // 자모 문자열(겹받침이면 2글자 아님 — JONG 테이블의 겹받침 문자 그대로)
        boolean hangul;
        char raw;
    }

    public String convert(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        Syl[] syls = new Syl[text.length()];
        for (int i = 0; i < text.length(); i++) {
            syls[i] = decompose(text.charAt(i));
        }
        applyLiaisonAndAssimilation(syls);

        StringBuilder out = new StringBuilder();
        for (int i = 0; i < syls.length; i++) {
            Syl s = syls[i];
            if (!s.hangul) {
                out.append(s.raw);
                continue;
            }
            Syl prev = (i > 0 && syls[i - 1].hangul) ? syls[i - 1] : null;
            Syl next = (i + 1 < syls.length && syls[i + 1].hangul) ? syls[i + 1] : null;
            boolean voiced = prev != null && isVoicingContext(prev.jong);
            if (prev != null && "ㄲㄸㅃㅆㅉ".indexOf(CHO.charAt(s.cho)) >= 0) {
                out.append('ッ'); // 단어 중간의 된소리는 촉음으로 표기(어떻게 → オットケ)
            }
            out.append(body(s, voiced));
            out.append(coda(s.jong, next));
        }
        return out.toString();
    }

    private Syl decompose(char c) {
        Syl s = new Syl();
        s.raw = c;
        if (c < 0xAC00 || c > 0xD7A3) {
            return s;
        }
        int code = c - 0xAC00;
        s.hangul = true;
        s.cho = code / (21 * 28);
        s.jung = (code % (21 * 28)) / 28;
        s.jong = JONG[code % 28];
        return s;
    }

    /** 연음 · ㅎ탈락 · 겹받침 정리 · 비음화 · ㄴ+ㄹ 유음화. 받침은 여기서 대표음으로 정리된다. */
    private void applyLiaisonAndAssimilation(Syl[] syls) {
        for (int i = 0; i < syls.length; i++) {
            Syl s = syls[i];
            if (!s.hangul || s.jong.isEmpty()) {
                continue;
            }
            Syl next = (i + 1 < syls.length && syls[i + 1].hangul) ? syls[i + 1] : null;
            boolean vowelFollows = next != null && next.cho == CHO_IEUNG;

            if (vowelFollows) {
                String jong = s.jong;
                if (jong.equals("ㅇ")) {
                    continue; // ㅇ받침은 연음하지 않는다(ng)
                }
                if (jong.equals("ㅎ") || jong.equals("ㄶ") || jong.equals("ㅀ")) {
                    // ㅎ은 탈락: ㄶ → ㄴ, ㅀ → ㄹ 이 다음 음절 초성으로 연음된다(괜찮아 → 괜차나)
                    s.jong = "";
                    if (!jong.equals("ㅎ")) {
                        next.cho = CHO.indexOf(jong.equals("ㄶ") ? 'ㄴ' : 'ㄹ');
                    }
                    continue;
                }
                String[] split = splitJong(jong);
                s.jong = split[0];
                int moved = CHO.indexOf(split[1].charAt(0));
                if (moved >= 0) {
                    next.cho = moved;
                }
                continue;
            }
            s.jong = representative(s.jong);
            if (next != null) {
                nasalize(s, next);
            }
        }
    }

    private void nasalize(Syl s, Syl next) {
        String nc = CHO.charAt(next.cho) + "";
        if (nc.equals("ㄴ") || nc.equals("ㅁ")) {
            switch (s.jong) {
                case "ㄱ" -> s.jong = "ㅇ";
                case "ㄷ" -> s.jong = "ㄴ";
                case "ㅂ" -> s.jong = "ㅁ";
                default -> { }
            }
        } else if (nc.equals("ㄹ")) {
            if (s.jong.equals("ㄴ")) {
                s.jong = "ㄹ"; // 신라 → 실라
            } else if (s.jong.equals("ㄱ") || s.jong.equals("ㅂ") || s.jong.equals("ㄷ")) {
                // 국력/법률 → ㄹ이 ㄴ으로: 받침이 비음화된다
                next.cho = CHO.indexOf('ㄴ');
                s.jong = s.jong.equals("ㄱ") ? "ㅇ" : s.jong.equals("ㅂ") ? "ㅁ" : "ㄴ";
            }
        }
    }

    /** 겹받침을 [남는 받침, 다음 음절로 넘어가는 자음]으로 나눈다. 홑받침이면 ["", 받침]. */
    private String[] splitJong(String jong) {
        return switch (jong) {
            case "ㄳ" -> new String[]{"ㄱ", "ㅅ"};
            case "ㄵ" -> new String[]{"ㄴ", "ㅈ"};
            case "ㄺ" -> new String[]{"ㄹ", "ㄱ"};
            case "ㄻ" -> new String[]{"ㄹ", "ㅁ"};
            case "ㄼ" -> new String[]{"ㄹ", "ㅂ"};
            case "ㄽ" -> new String[]{"ㄹ", "ㅅ"};
            case "ㄾ" -> new String[]{"ㄹ", "ㅌ"};
            case "ㄿ" -> new String[]{"ㄹ", "ㅍ"};
            case "ㅄ" -> new String[]{"ㅂ", "ㅅ"};
            case "ㄲ" -> new String[]{"", "ㄲ"};
            case "ㅆ" -> new String[]{"", "ㅆ"};
            default -> new String[]{"", jong};
        };
    }

    /** 음절 끝에서 실제로 나는 대표 받침(ㄱㄴㄷㄹㅁㅂㅇ)으로 정리. */
    private String representative(String jong) {
        return switch (jong) {
            case "ㄱ", "ㄲ", "ㅋ", "ㄳ", "ㄺ" -> "ㄱ";
            case "ㄴ", "ㄵ", "ㄶ" -> "ㄴ";
            case "ㄷ", "ㅅ", "ㅆ", "ㅈ", "ㅊ", "ㅌ", "ㅎ" -> "ㄷ";
            case "ㄹ", "ㄼ", "ㄽ", "ㄾ", "ㅀ" -> "ㄹ";
            case "ㅁ", "ㄻ" -> "ㅁ";
            case "ㅂ", "ㅍ", "ㅄ", "ㄿ" -> "ㅂ";
            case "ㅇ" -> "ㅇ";
            default -> "";
        };
    }

    private boolean isVoicingContext(String prevJong) {
        // 받침이 없거나 울림 받침(ㄴㅁㅇㄹ)이면 이어지는 ㄱㄷㅂㅈ이 탁음화
        return prevJong.isEmpty() || prevJong.equals("ㄴ") || prevJong.equals("ㅁ")
                || prevJong.equals("ㅇ") || prevJong.equals("ㄹ");
    }

    private String body(Syl s, boolean voiced) {
        char cho = CHO.charAt(s.cho);
        int jung = s.jung;
        int slot = JUNG_SLOT[jung];
        String[] pair = ROWS[s.cho];
        boolean canVoice = voiced && pair[1] != null;
        String row = canVoice ? pair[1] : pair[0];
        String[] cells = row.split(",");

        if (slot >= 0) {
            // ㅢ는 아래 w계열에서 처리(slot -1). ㅡ(slot 2)는 ウ단, ㅓ(4)는 オ단.
            if (cho == 'ㅇ' && jung == JUNG.indexOf('ㅡ')) {
                return "ウ";
            }
            return cells[slot];
        }
        // w계열 / ㅢ
        if (jung == JUNG_UI) {
            return cho == 'ㅇ' ? "ウィ" : cells[2].replaceAll("[ゥ]", "") + "イ";
        }
        String small = switch (jung) {
            case JUNG_WA -> "ァ";
            case JUNG_WAE, JUNG_OE, JUNG_WE -> "ェ";
            case JUNG_WO -> "ォ";
            case JUNG_WI -> "ィ";
            default -> "";
        };
        if (cho == 'ㅇ') {
            return switch (jung) {
                case JUNG_WA -> "ワ";
                case JUNG_WAE, JUNG_OE, JUNG_WE -> "ウェ";
                case JUNG_WO -> "ウォ";
                default -> "ウィ";
            };
        }
        // 자음의 ウ단 + 작은 모음 (과 → クァ, 훠 → フォ)
        String u = cells[2];
        if (u.endsWith("ゥ")) {
            u = u.substring(0, u.length() - 1) + "ゥ";
        }
        return u.length() > 1 ? u.charAt(0) + small : u + small;
    }

    /** 받침 → 가타카나. 이미 대표음으로 정리된 받침이어야 한다(겹받침은 연음으로만 남을 수 있음). */
    private String coda(String jong, Syl next) {
        if (jong.isEmpty()) {
            return "";
        }
        String rep = representative(jong);
        boolean obstruentFollows = next != null && "ㄱㄲㄷㄸㅂㅃㅅㅆㅈㅉㅊㅋㅌㅍ".indexOf(CHO.charAt(next.cho)) >= 0;
        return switch (rep) {
            case "ㄱ" -> obstruentFollows ? "ッ" : "ク";
            case "ㄷ" -> "ッ";
            case "ㅂ" -> obstruentFollows ? "ッ" : "プ";
            case "ㄴ", "ㅇ" -> "ン";
            case "ㅁ" -> "ム";
            case "ㄹ" -> "ル";
            default -> "";
        };
    }
}

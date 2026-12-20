package com.utago.nlp;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.ko.KoreanTokenizer;
import org.apache.lucene.analysis.ko.POS;
import org.apache.lucene.analysis.ko.dict.Dictionary;
import org.apache.lucene.analysis.ko.tokenattributes.PartOfSpeechAttribute;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute;
import org.apache.lucene.util.AttributeFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 한국어 가사를 형태소 분석해서 단어장/뜻 팝업용 단어 단위로 나눈다 — JapaneseTokenizerService의
 * 한국어 버전. Lucene Nori(mecab-ko-dic 기반)를 쓰며, 순수 자바라 외부 호출이 없다.
 *
 * Nori는 "사랑하는"을 사랑(NNG)+하(XSV)+는(ETM)처럼 형태소로 쪼개 준다. 학습자에게 필요한 건
 * 사전형이라서, 용언은 어간+"다"로 복원하고(먹어→먹다) "명사+하다/되다" 파생 용언은 하나의
 * 단어(사랑하다)로 합친다. 조사/어미/보조용언 같은 문법 요소는 vocabWorthy=false로 표시한다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KoreanTokenizerService {

    /** 단어장에 올릴 만한 품사(사전형을 가진 내용어). */
    private static final Set<String> VOCAB_TAGS = Set.of("NNG", "NNP", "NR", "NP", "VV", "VA", "MAG", "MAJ");
    private static final Set<String> PREDICATE_TAGS = Set.of("VV", "VA", "VX");
    private static final Set<String> NOUN_STEM_TAGS = Set.of("NNG", "NNP", "NR", "XR");

    private final HangulToKatakanaConverter hangulToKatakanaConverter;

    public record TokenSpan(
            String surface,
            int charOffsetStart,
            int charOffsetEnd,
            /** 사전형(기본형) — Word.lemma 로 저장/재사용되는 값 */
            String baseForm,
            /** 기본형의 가타카나 발음 */
            String lemmaReading,
            /** mecab-ko-dic 품사 태그(NNG, VV, VA, MAG …) */
            String partOfSpeech,
            boolean vocabWorthy
    ) {}

    /** 형태소 하나(Nori 분해 단위). 합성 토큰이면 같은 토큰의 오프셋을 공유한다. */
    private record Piece(String surface, String tag, int start, int end) {}

    public List<TokenSpan> tokenize(String text) {
        List<TokenSpan> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        List<Piece> pieces = analyze(text);
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);

            // 명사/어근 + 하다·되다 등(XSV/XSA) → 한 단어(사랑+하 → 사랑하다)
            if (NOUN_STEM_TAGS.contains(p.tag()) && i + 1 < pieces.size()) {
                Piece next = pieces.get(i + 1);
                if (next.tag().equals("XSV") || next.tag().equals("XSA")) {
                    String lemma = p.surface() + next.surface() + "다";
                    String pos = next.tag().equals("XSA") ? "VA" : "VV";
                    result.add(span(text, p.start(), next.end(), lemma, pos));
                    i++;
                    continue;
                }
            }
            if (PREDICATE_TAGS.contains(p.tag())) {
                result.add(span(text, p.start(), p.end(), p.surface() + "다", p.tag()));
            } else {
                result.add(span(text, p.start(), p.end(), p.surface(), p.tag()));
            }
        }
        return result;
    }

    /** 사전형 하나의 가타카나 발음(Word.reading 저장용). */
    public String readingForLemma(String lemma) {
        return hangulToKatakanaConverter.convert(lemma);
    }

    private TokenSpan span(String text, int start, int end, String lemma, String pos) {
        boolean worthy = VOCAB_TAGS.contains(pos) && containsHangul(lemma);
        String surface = text.substring(start, end);
        return new TokenSpan(surface, start, end, lemma,
                worthy ? hangulToKatakanaConverter.convert(lemma) : null, pos, worthy);
    }

    private boolean containsHangul(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xAC00 && c <= 0xD7A3) {
                return true;
            }
        }
        return false;
    }

    private List<Piece> analyze(String text) {
        List<Piece> pieces = new ArrayList<>();
        // 토크나이저는 스레드 안전하지 않아서 호출마다 새로 만든다(사전 데이터 자체는 정적으로 공유됨).
        try (KoreanTokenizer tokenizer = new KoreanTokenizer(
                AttributeFactory.DEFAULT_ATTRIBUTE_FACTORY, null,
                KoreanTokenizer.DecompoundMode.NONE, false, true)) {
            CharTermAttribute term = tokenizer.addAttribute(CharTermAttribute.class);
            OffsetAttribute offset = tokenizer.addAttribute(OffsetAttribute.class);
            PartOfSpeechAttribute pos = tokenizer.addAttribute(PartOfSpeechAttribute.class);
            tokenizer.setReader(new StringReader(text));
            tokenizer.reset();
            while (tokenizer.incrementToken()) {
                int start = offset.startOffset();
                int end = offset.endOffset();
                Dictionary.Morpheme[] morphemes = pos.getMorphemes();
                if (morphemes != null && morphemes.length > 0) {
                    for (Dictionary.Morpheme m : morphemes) {
                        pieces.add(new Piece(m.surfaceForm, tagName(m.posTag), start, end));
                    }
                } else {
                    pieces.add(new Piece(term.toString(), tagName(pos.getLeftPOS()), start, end));
                }
            }
            tokenizer.end();
        } catch (IOException e) {
            log.warn("[KoreanTokenizerService] 형태소 분석 실패: {}", e.getMessage());
        }
        return pieces;
    }

    private String tagName(POS.Tag tag) {
        return tag == null ? "UNKNOWN" : tag.name();
    }
}

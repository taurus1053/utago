package com.utago.grammar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utago.ai.AnthropicClient;
import com.utago.common.Lang;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 곡과 무관한 "문법 사전"(GrammarEntry) 마스터 데이터를 다루는 서비스 — claude/기획_정리.md,
 * 2026-10-08 "노래 속 문법 말고 기본 문법도 공부하게 해달라" 요청으로 신설.
 *
 * 두 가지 역할:
 * 1) generateForLevel — 레벨 하나(N5~N1)를 TARGET_PER_LEVEL 개수만큼 채울 때까지 AI를
 *    여러 번(배치) 호출한다(GrammarEntrySeedRunner가 서버 기동 시 호출). (2026-10-10) 처음엔
 *    레벨당 20개 한 번만 호출했는데, 실제 JLPT 교재 분량에 비해 턱없이 적다는 피드백으로
 *    배치 누적 방식으로 바꿨다 — 한 배치(BATCH_SIZE개)씩 AI에게 요청하고, 이미 만든 패턴은
 *    다음 배치 프롬프트에 알려줘서 중복 없이 목표치까지 쌓는다.
 * 2) findOrCreateEntry — GrammarPointService가 곡의 문법 포인트를 뽑을 때, 같은 패턴이 이미
 *    문법 사전에 있으면 그 항목에 연결하고, 없으면 새로 만들어 연결한다. 이렇게 하면 곡을
 *    등록할 때마다 문법 사전이 자연스럽게 풍부해지고, 문법 상세 화면에서 "이 문법이 쓰인
 *    노래"를 역으로 찾을 수 있다.
 */
@Service
@RequiredArgsConstructor
public class GrammarEntryService {

    private static final Logger log = LoggerFactory.getLogger(GrammarEntryService.class);

    /** 배치(AI 호출 1번)당 요청할 문법 항목 개수. */
    private static final int BATCH_SIZE = 20;

    /**
     * 레벨별 최종 목표 개수 — 실제 JLPT 문법 분포에 가깝게 레벨별로 차등(쉬운 레벨일수록
     * 다루는 문법 자체가 적다). 전부 AI 생성이라 실제 교재와 완전히 일치하진 않지만,
     * 20개 고정보다는 훨씬 교재에 가까운 분량.
     */
    private static final Map<GrammarLevel, Integer> TARGET_PER_LEVEL = Map.of(
            GrammarLevel.N5, 60,
            GrammarLevel.N4, 80,
            GrammarLevel.N3, 100,
            GrammarLevel.N2, 120,
            GrammarLevel.N1, 150
    );

    /** 배치를 무한히 반복하지 않도록 — BATCH_SIZE(20) × 10 = 200으로 가장 큰 목표(N1 150)도 충분히 커버. */
    private static final int MAX_BATCHES_PER_LEVEL = 10;

    private final AnthropicClient anthropicClient;
    private final GrammarEntryRepository grammarEntryRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public boolean isAvailable() {
        return anthropicClient.isConfigured();
    }

    /** GrammarEntrySeedRunner가 "이 레벨이 이미 목표치만큼 채워졌는지"를 판단할 때 쓴다. */
    public int targetFor(GrammarLevel level) {
        return TARGET_PER_LEVEL.getOrDefault(level, BATCH_SIZE);
    }

    /**
     * 노래 속 문법(GrammarPointService)이 추출한 패턴을 문법 사전과 연결한다. 이미 같은
     * 패턴(공백/대소문자 무시)이 있으면 그걸 재사용하고, 없으면 새로 만들어 저장한다.
     * pattern이 비어있으면 연결할 게 없으므로 null을 돌려준다(호출 측은 그냥 연결 없이 저장).
     */
    @Transactional
    public GrammarEntry findOrCreateEntry(Lang lang, String pattern, String meaning,
                                           GrammarLevel level, String explanation) {
        if (pattern == null || pattern.isBlank()) {
            return null;
        }
        Optional<GrammarEntry> existing = grammarEntryRepository.findByLangAndNormalizedPattern(lang, pattern);
        if (existing.isPresent()) {
            return existing.get();
        }
        GrammarEntry entry = GrammarEntry.builder()
                .lang(lang)
                // 곡 맥락에서는 레벨 추정이 빗나갈 수 있어, 못 받으면 중간값(N3)으로 폴백.
                .level(level != null ? level : GrammarLevel.N3)
                .pattern(pattern.trim())
                .meaning(meaning != null && !meaning.isBlank() ? meaning.trim() : pattern.trim())
                .explanation(explanation != null ? explanation : "")
                .build();
        return grammarEntryRepository.save(entry);
    }

    /**
     * 레벨 하나를 TARGET_PER_LEVEL개가 쌓일 때까지 여러 배치로 나눠 AI를 반복 호출한다.
     * 배치마다 지금까지 쌓인 패턴 목록을 프롬프트에 같이 넘겨 중복을 피하고, 목표치에
     * 도달하거나 MAX_BATCHES_PER_LEVEL에 닿거나 한 배치가 빈 결과를 돌려주면 멈춘다.
     * (한 서버 기동 안에서 전부 처리 — GrammarEntrySeedRunner는 레벨당 한 번만 이 메서드를 부른다.)
     */
    @Transactional
    public List<GrammarEntry> generateForLevel(GrammarLevel level) {
        if (!anthropicClient.isConfigured()) {
            return List.of();
        }
        int target = TARGET_PER_LEVEL.getOrDefault(level, BATCH_SIZE);
        List<GrammarEntry> saved = new ArrayList<>();
        int batch = 0;
        // 같은 트랜잭션 안에서 save()한 항목은 countByLevel / findByLevelOrderByIdAsc에 이미
        // 반영되므로(IDENTITY 즉시 INSERT), saved.size()를 따로 더하면 이중 집계가 된다.
        while (grammarEntryRepository.countByLevel(level) < target
                && batch < MAX_BATCHES_PER_LEVEL) {
            batch++;
            // 이번 기동에서 앞선 배치가 저장한 패턴도 여기에 이미 포함돼 있어 중복 방지 프롬프트에 반영된다.
            List<String> existingPatterns = grammarEntryRepository.findByLevelOrderByIdAsc(level)
                    .stream().map(GrammarEntry::getPattern).toList();
            List<GrammarEntry> batchSaved = generateBatch(level, existingPatterns);
            log.info("[GrammarEntryService] {} 레벨 배치 {}/{}: {}건 생성 (누적 {}건, 목표 {}건)",
                    level, batch, MAX_BATCHES_PER_LEVEL, batchSaved.size(),
                    grammarEntryRepository.countByLevel(level), target);
            if (batchSaved.isEmpty()) {
                // AI가 더 뽑아내지 못하면(이미 패턴이 거의 소진됐거나 호출 실패) 무한 반복하지 않고 멈춘다.
                break;
            }
            saved.addAll(batchSaved);
        }
        log.info("[GrammarEntryService] {} 레벨 문법 생성 완료: 이번에 {}건 생성 (배치 {}회)", level, saved.size(), batch);
        return saved;
    }

    /**
     * 배치 한 번(AI 호출 1번) — existingPatterns를 프롬프트에 알려줘서 중복 패턴을 피하고,
     * 그래도 겹치는 게 오면 저장 직전에 한 번 더 걸러낸다(DB에 이미 있는 패턴 포함).
     */
    private List<GrammarEntry> generateBatch(GrammarLevel level, List<String> existingPatterns) {
        String prompt = buildPrompt(level, existingPatterns);
        // (2026-10-09) 4000으로는 N1처럼 설명이 길어지는 레벨에서 응답이 배열 중간에 잘려
        // JSON 파싱이 통째로 실패하는 문제가 있었다 — 재기동해도 매번 같은 지점에서 잘려서
        // 영영 안 채워짐. 여유 있게 올려서 끝까지 받는다(모자라면 parse()의 salvage 경로가
        // 그래도 완성된 항목만은 건져서 저장한다).
        Optional<String> raw = anthropicClient.complete(prompt, 8000);
        if (raw.isEmpty()) {
            return List.of();
        }

        List<ParsedEntry> parsed = parse(raw.get());
        if (parsed.isEmpty()) {
            return List.of();
        }

        List<GrammarEntry> saved = new ArrayList<>();
        for (ParsedEntry p : parsed) {
            if (p.pattern() == null || p.pattern().isBlank()
                    || p.meaning() == null || p.meaning().isBlank()
                    || p.explanation() == null || p.explanation().isBlank()) {
                continue;
            }
            if (grammarEntryRepository.findByLangAndNormalizedPattern(Lang.JA, p.pattern()).isPresent()) {
                continue;
            }
            saved.add(grammarEntryRepository.save(GrammarEntry.builder()
                    .lang(Lang.JA)
                    .level(level)
                    .pattern(p.pattern().trim())
                    .meaning(p.meaning().trim())
                    .explanation(p.explanation().trim())
                    .structure(p.structure())
                    .exampleSentence(p.exampleSentence())
                    .exampleTranslation(p.exampleTranslation())
                    .build()));
        }
        return saved;
    }

    private record ParsedEntry(
            String pattern, String meaning, String explanation,
            String structure, String exampleSentence, String exampleTranslation
    ) {}

    private String buildPrompt(GrammarLevel level, List<String> existingPatterns) {
        StringBuilder sb = new StringBuilder();
        sb.append("너는 일본어(JLPT) 문법 교재 편집자다. JLPT ").append(level).append(" 수준의 핵심 문법 패턴을 ");
        sb.append("정확히 ").append(BATCH_SIZE).append("개 뽑아라. 그 레벨 교재에 실제로 나오는 ");
        sb.append("대표적이고 중요한 패턴 위주로, 서로 겹치지 않게 골라라. ");
        if (existingPatterns != null && !existingPatterns.isEmpty()) {
            sb.append("아래 패턴들은 이미 다뤘으니 절대 중복해서 내지 마라: ");
            sb.append(String.join(", ", existingPatterns));
            sb.append(". ");
        }
        sb.append("각 항목은 다음 필드를 가진 JSON 객체여야 한다: ");
        sb.append("pattern(문법 패턴 표제, 예: \"〜ている\"), ");
        sb.append("meaning(한국어로 짧은 뜻 한 줄), ");
        sb.append("explanation(한국어로 2~3문장, 용법/뉘앙스 설명), ");
        sb.append("structure(접속 형태, 예: \"동사 て형 + いる\"), ");
        sb.append("exampleSentence(이 문법이 쓰인 일본어 예문 한 문장), ");
        sb.append("exampleTranslation(그 예문의 한국어 번역). ");
        sb.append("반드시 JSON 배열로만 응답하고, 다른 설명이나 마크다운, 코드블록 표시 없이 순수 JSON만 출력하라.");
        return sb.toString();
    }

    private List<ParsedEntry> parse(String text) {
        try {
            int start = text.indexOf('[');
            int end = text.lastIndexOf(']');
            String json = (start >= 0 && end > start) ? text.substring(start, end + 1) : text;
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                return List.of();
            }
            return toEntries(node);
        } catch (Exception e) {
            // 응답이 max_tokens에 걸려 배열 중간에서 잘렸을 수 있다 — 끝까지 닫힌 마지막
            // 항목까지만 잘라서 다시 파싱을 시도한다("][" 보정). 그래도 안 되면 포기.
            List<ParsedEntry> salvaged = parseSalvaged(text);
            if (!salvaged.isEmpty()) {
                log.warn("[GrammarEntryService] 응답이 중간에 잘려 전체 파싱 실패 — 완성된 항목 {}개만 복구",
                        salvaged.size());
                return salvaged;
            }
            log.warn("[GrammarEntryService] 응답 파싱 실패: {} (응답 길이={}자)", e.getMessage(), text.length());
            return List.of();
        }
    }

    private List<ParsedEntry> parseSalvaged(String text) {
        int start = text.indexOf('[');
        int lastClose = text.lastIndexOf('}');
        if (start < 0 || lastClose <= start) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(text.substring(start, lastClose + 1) + "]");
            return node.isArray() ? toEntries(node) : List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<ParsedEntry> toEntries(JsonNode arrayNode) {
        List<ParsedEntry> out = new ArrayList<>();
        for (JsonNode inner : arrayNode) {
            out.add(new ParsedEntry(
                    inner.path("pattern").asText(null),
                    inner.path("meaning").asText(null),
                    inner.path("explanation").asText(null),
                    inner.path("structure").asText(null),
                    inner.path("exampleSentence").asText(null),
                    inner.path("exampleTranslation").asText(null)
            ));
            if (out.size() >= BATCH_SIZE) {
                break;
            }
        }
        return out;
    }
}

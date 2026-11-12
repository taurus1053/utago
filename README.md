# 歌語 Utago

好きな曲の歌詞で言語を学ぶWebサービスです。まずは日本語学習から対応しています。

[한국어 README](./README.ko.md)

> 開発状況: 開発中（ベータ）／個人開発（1名）／未デプロイ

## 概要

- **名前の由来**: 歌（うた）＋ 語（ご）
- **コンセプト**: 好きな曲の歌詞を、そのまま学習教材にする
- **対応言語（UI）**: 韓国語・日本語・英語

## 主な機能

- 歌詞の形態素解析による単語抽出（Kuromoji）と、辞書（JMdict）・Claude API による意味の表示
- 単語帳の作成、学習ゲーム、JLPTレベル別の単語帳
- YouTube埋め込みプレーヤーでの再生
- 掲示板（投稿・コメント・返信・いいね・保存）、フレンド、通知、称号、連続学習記録
- 通報・管理者機能
- UIの多言語対応（react-i18next、サーバーのエラーコードも翻訳）

## 技術スタック

| 領域 | 技術 |
|---|---|
| バックエンド | Java 21, Spring Boot 3.3, Spring Data JPA, Spring Security (JWT), MySQL, Flyway |
| フロントエンド | React 18, Vite 5, react-router-dom 6, react-i18next (JavaScript) |
| 外部連携 | Kuromoji, JMdict, Claude API, YouTube IFrame Player |

## 設計上のポイント

- **著作権への配慮**: ユーザーが入力した歌詞は、本人だけが見られる非公開（PRIVATE）で保存します。公開カタログは、ライセンスを取得したものかオリジナルのコンテンツだけにする方針です。
- **べき等な起動時処理**: データ修復・辞書補完は、何度実行しても結果が同じになるように設計しています。
- **データの整合性**: コメント数のキャッシュを、返信の連鎖削除に合わせて更新します。
- **エラーの多言語化**: サーバーはエラーコードを返し、フロントエンドがユーザーの言語に翻訳します。

## プロジェクト構成

```
utago/
├── docs/            # 企画・設計ドキュメント
├── backend/         # Spring Boot REST API
└── frontend-web/    # React Webクライアント
```

## 起動方法

### 1. バックエンド

```bash
cd backend
cp src/main/resources/application-local.yml.example src/main/resources/application-local.yml
# DB接続情報・APIキーなどを入力（このファイルはGitにコミットされません）

# MySQL 8 を起動してから
./gradlew bootRun     # http://localhost:8080
```

### 2. フロントエンド

```bash
cd frontend-web
cp .env.example .env
npm install
npm run dev           # http://localhost:5173
```

## 今後の予定

- 自動テストの追加
- デプロイ（JWTシークレットの環境変数化を含む）
- 通知のリアルタイム化（現在は30秒ポーリング）
- ライセンス取得済みコンテンツによる公開カタログ

## ライセンス・クレジット

- 辞書データ: [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html)（CC BY-SA）
- 歌詞は著作権者に帰属します。本サービスは歌詞を一般公開しません。

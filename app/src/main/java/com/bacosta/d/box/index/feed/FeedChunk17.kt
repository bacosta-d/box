package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk17(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-ai-01",
    lang = "英文",
    group = "AI",
    items = listOf(
        f("Latent.Space", "https://www.latent.space/feed", "https://www.latent.space/"),
        f("DeepMind", "https://deepmind.com/blog/rss"),
        f("Google AI Blog", "https://ai.googleblog.com/feeds/posts/default"),
        f("Google DeepMind News", "https://deepmind.google/blog/rss.xml", "https://deepmind.google/blog/"),
        f("Anthropic News", "https://rsshub.bestblogs.dev/anthropic/news"),
        f("Ben's Bites", "https://bensbites.substack.com/feed"),
        f("Hugging Face Blog", "https://huggingface.co/blog/feed.xml"),
        f("Jina AI", "https://jina.ai/feed.rss", "https://jina.ai/news"),
        f("AI Musings by Mu", "https://kelvinmu.substack.com/feed"),
        f("Last Week in AI", "https://lastweekin.ai/feed", "https://lastweekin.ai/"),
        f("The Batch - DeepLearning.AI", "https://www.deeplearning.ai/the-batch/rss/"),
        f("LangChain Blog", "https://blog.langchain.com/rss/", "https://blog.langchain.com/"),
        f("ElevenLabs Blog", "https://api.bestblogs.dev/feed/elevenLabsBlog", "https://elevenlabs.io/blog"),
        f("Apple Machine Learning Research", "https://machinelearning.apple.com/rss.xml", "https://machinelearning.apple.com/"),
        f("A Few Thoughts on Cryptographic Engineering", "https://blog.cryptographyengineering.com/feed/", "https://blog.cryptographyengineering.com/"),
        f("OpenAI News", "https://openai.com/blog/rss.xml", "https://openai.com/news"),
        f("The Batch | DeepLearning.AI | AI News & Insights", "https://rsshub.bestblogs.dev/deeplearning/the-batch", "https://www.deeplearning.ai/the-batch/"),
    ),
)

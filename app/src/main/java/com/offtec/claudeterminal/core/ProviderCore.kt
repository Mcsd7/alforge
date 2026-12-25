package com.offtec.claudeterminal.core

object ProviderCore {
    val presets=mapOf("gemini" to listOf("gemini-3.1-flash-lite","gemini-3.5-flash-lite"),"groq" to listOf("openai/gpt-oss-120b","llama-3.3-70b-versatile","qwen/qwen3-32b","openai/gpt-oss-20b"),"nvidia" to listOf("meta/llama-3.3-70b-instruct","deepseek-ai/deepseek-r1","qwen/qwen2.5-coder-32b-instruct","openai/gpt-oss-120b"),"inferway" to listOf("qwen/qwen4-35b-a3b-uncensored","inferway/qwen3.8-27b-uncensored"))
    val bases=mapOf("gemini" to "https://generativelanguage.googleapis.com/v1beta","groq" to "https://api.groq.com/openai/v1","nvidia" to "https://integrate.api.nvidia.com/v1","inferway" to "https://api.inferway.ai/v1")
    val inferwayFree="qwen/qwen4-35b-a3b-uncensored"
    val inferwayPaid="inferway/qwen3.8-27b-uncensored"
    fun isPaidModel(provider:String,model:String)=provider.lowercase()=="inferway"&&model==inferwayPaid
    fun modelLabel(provider:String,model:String):String=if(provider.lowercase()=="inferway")when(model){inferwayFree->"Qwen4 35B-A3B Uncensored (grátis, recomendado)";inferwayPaid->"Qwen3.8 27B Uncensored (PAGO, sem cota grátis)";else->model}else model
    fun providerGuide(provider:String):String=if(provider.lowercase()=="inferway")"Qwen sem censura: crie conta grátis em inferway.ai, abra o console, copie a chave (inferway_live_...) e cole aqui. O Qwen4 tem cota grátis diária; o Qwen3.8 é pago. Se o console mostrar limite 'Free tier only', mantenha-o ligado para não gastar saldo." else ""
    fun presetModels(provider:String)=presets[provider.lowercase()].orEmpty()
    fun presetBase(provider:String)=bases[provider.lowercase()].orEmpty()
    fun migrateProvider(id:String,base:String):String=when(legacyProvider(id,base)){"gemini"->"gemini";"groq"->"groq";"nvidia"->"nvidia";"inferway"->"inferway";else->""}
    fun rotation(provider:String,chosen:String,configured:List<String> = emptyList()):List<String> { val all=(listOf(chosen)+configured.ifEmpty{presetModels(provider)}).filter{it.isNotBlank()}.distinct(); return if(provider.lowercase()=="inferway"&&!isPaidModel(provider,chosen))all.filter{!isPaidModel(provider,it)} else all }
    fun legacyProvider(id:String,base:String):String=when { id=="provider1"||base.contains("generativelanguage.googleapis.com")->"gemini"; base.contains("api.groq.com")->"groq";base.contains("integrate.api.nvidia.com")->"nvidia";base.contains("api.inferway.ai")->"inferway";else->"openai" }
    fun testKeyMessage(secret:String)=if(secret.isBlank())"Informe e salve uma API key antes de testar." else null
    fun normalizeBase(url:String):String=url.trim().trimEnd('/')
    fun openAiModels(json:String):List<String> { require(json.trimStart().startsWith("{")) { "JSON invalido" }; val data=Regex("\\\"data\\\"\\s*:\\s*\\[(.*?)]",RegexOption.DOT_MATCHES_ALL).find(json)?.groupValues?.get(1) ?: error("JSON invalido"); return Regex("\\\"id\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").findAll(data).map{it.groupValues[1]}.distinct().sorted().toList() }
    fun geminiModels(json:String):List<String> { require(json.trimStart().startsWith("{")) { "JSON invalido" }; val models=Regex("\\\"models\\\"\\s*:\\s*\\[").find(json)?.let{json.substring(it.range.last+1)} ?: error("JSON invalido"); return Regex("\\{(.*?)\\}",RegexOption.DOT_MATCHES_ALL).findAll(models).mapNotNull { o -> val body=o.groupValues[1]; val supported=Regex("\\\"supportedGenerationMethods\\\"\\s*:\\s*\\[([^]]*)]",RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1); if(supported!=null&&!supported.contains("generateContent"))null else Regex("\\\"name\\\"\\s*:\\s*\\\"(?:models/)?([^\\\"]+)\\\"").find(body)?.groupValues?.get(1) }.distinct().sorted().toList() }
    fun freeFirst(ids:List<String>)=ids.sortedWith(compareByDescending<String>{it.contains("free",true)||it.contains("gratis",true)}.thenBy{it})
    fun httpError(code:Int):String=when(code){400->"Requisicao invalida (HTTP 400).";401,403->"Chave invalida ou sem permissao (HTTP $code).";402->"Sem saldo ou cota neste provedor (HTTP 402). Confira o saldo/cota gratuita no console ou escolha um modelo grátis.";404->"Base ou modelo nao encontrado (HTTP 404).";429->"Quota ou limite de requisicoes atingido (HTTP 429).";in 500..599->"Provedor indisponivel (HTTP $code).";else->"Falha HTTP $code."}
    fun selectModel(models:List<String>,chosen:String):String=chosen.takeIf{it in models}?:models.firstOrNull().orEmpty()
    fun mask(key:String)=if(key.isEmpty()) "" else "****"+key.takeLast(4)
}

enum class SetupStage { ROOTFS, NODE, LIBATOMIC, CLAUDE, DONE }
object SetupState {
    fun read(file:java.io.File):SetupStage=runCatching{SetupStage.valueOf(file.readText().trim())}.getOrDefault(SetupStage.ROOTFS)
    fun write(file:java.io.File,stage:SetupStage){file.parentFile?.mkdirs();file.writeText(stage.name)}
}

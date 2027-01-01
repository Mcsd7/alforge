package com.offtec.claudeterminal.core

object ProviderCore {
    val presets=mapOf("gemini" to listOf("gemini-3.1-flash-lite","gemini-3.5-flash-lite"),"groq" to listOf("openai/gpt-oss-120b","llama-3.3-70b-versatile","qwen/qwen3-32b","openai/gpt-oss-20b"),"nvidia" to listOf("meta/llama-3.3-70b-instruct","deepseek-ai/deepseek-r1","qwen/qwen2.5-coder-32b-instruct","openai/gpt-oss-120b"),"inferway" to listOf("qwen/qwen4-35b-a3b-uncensored","inferway/qwen3.8-27b-uncensored"))
    val bases=mapOf("gemini" to "https://generativelanguage.googleapis.com/v1beta","groq" to "https://api.groq.com/openai/v1","nvidia" to "https://integrate.api.nvidia.com/v1","inferway" to "https://api.inferway.ai/v1")
    fun resolve(provider:String,hasKey:Boolean):String=provider.lowercase().takeIf{it in bases&&hasKey}.orEmpty()
    val inferwayFree="qwen/qwen4-35b-a3b-uncensored"
    val inferwayPaid="inferway/qwen3.8-27b-uncensored"
    fun isPaidModel(provider:String,model:String)=provider.lowercase()=="inferway"&&model==inferwayPaid
    fun modelLabel(provider:String,model:String):String=if(provider.lowercase()=="inferway")when(model){inferwayFree->"Qwen4 35B-A3B Uncensored (grátis, recomendado)";inferwayPaid->"Qwen3.8 27B Uncensored (PAGO, sem cota grátis)";else->model}else model
    fun providerGuide(provider:String):String=when(provider.lowercase()){
        "gemini"->"1. Acesse aistudio.google.com/apikey. 2. Entre na sua conta Google e toque em criar chave. 3. Copie a chave e cole aqui. A cota grátis depende do modelo."
        "groq"->"1. Acesse console.groq.com/keys. 2. Entre ou crie uma conta. 3. Crie e copie uma chave, depois cole aqui. A cota grátis tem limites de uso."
        "nvidia"->"1. Acesse build.nvidia.com. 2. Entre ou crie uma conta. 3. Abra um modelo, gere uma chave e cole aqui. A disponibilidade pode variar."
        "inferway"->"1. Acesse inferway.ai e crie uma conta grátis. 2. Abra o console e copie sua chave (inferway_live_...). 3. Cole aqui. Qwen4 tem cota grátis diária; Qwen3.8 é pago."
        else->""
    }
    fun providerUrl(provider:String):String=when(provider.lowercase()){"gemini"->"https://aistudio.google.com/apikey";"groq"->"https://console.groq.com/keys";"nvidia"->"https://build.nvidia.com";"inferway"->"https://inferway.ai";else->""}
    fun presetModels(provider:String)=presets[provider.lowercase()].orEmpty()
    fun presetBase(provider:String)=bases[provider.lowercase()].orEmpty()
    fun migrateProvider(id:String,base:String):String=when(legacyProvider(id,base)){"gemini"->"gemini";"groq"->"groq";"nvidia"->"nvidia";"inferway"->"inferway";else->""}
    fun rotation(provider:String,chosen:String,configured:List<String> = emptyList()):List<String> { val all=(listOf(chosen)+configured.ifEmpty{presetModels(provider)}).filter{it.isNotBlank()}.distinct(); return if(provider.lowercase()=="inferway"&&!isPaidModel(provider,chosen))all.filter{!isPaidModel(provider,it)} else all }
    fun legacyProvider(id:String,base:String):String=when { id=="provider1"||base.contains("generativelanguage.googleapis.com")->"gemini"; base.contains("api.groq.com")->"groq";base.contains("integrate.api.nvidia.com")->"nvidia";base.contains("api.inferway.ai")->"inferway";else->"openai" }
    fun testKeyMessage(secret:String)=if(secret.isBlank())"Informe e salve uma API key antes de testar." else null
    fun normalizeBase(url:String):String=url.trim().trimEnd('/')
    fun openAiModels(json:String):List<String> { require(json.trimStart().startsWith("{")) { "JSON invalido" }; if(!Regex("\\\"data\\\"\\s*:\\s*\\[").containsMatchIn(json)) error("JSON invalido"); return Regex("\\\"id\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").findAll(json).map{it.groupValues[1]}.distinct().sorted().toList() }
    fun geminiModels(json:String):List<String> { require(json.trimStart().startsWith("{")) { "JSON invalido" }; val models=Regex("\\\"models\\\"\\s*:\\s*\\[").find(json)?.let{json.substring(it.range.last+1)} ?: error("JSON invalido"); return Regex("\\{(.*?)\\}",RegexOption.DOT_MATCHES_ALL).findAll(models).mapNotNull { o -> val body=o.groupValues[1]; val supported=Regex("\\\"supportedGenerationMethods\\\"\\s*:\\s*\\[([^]]*)]",RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1); if(supported!=null&&!supported.contains("generateContent"))null else Regex("\\\"name\\\"\\s*:\\s*\\\"(?:models/)?([^\\\"]+)\\\"").find(body)?.groupValues?.get(1) }.distinct().sorted().toList() }
    fun freeFirst(ids:List<String>)=ids.sortedWith(compareByDescending<String>{it.contains("free",true)||it.contains("gratis",true)}.thenBy{it})
    fun httpError(code:Int):String=when(code){400->"Requisicao invalida (HTTP 400).";401,403->"Chave invalida ou sem permissao (HTTP $code).";402->"Sem saldo ou cota neste provedor (HTTP 402). Confira o saldo/cota gratuita no console ou escolha um modelo grátis.";404->"Base ou modelo nao encontrado (HTTP 404).";429->"Quota ou limite de requisicoes atingido (HTTP 429).";in 500..599->"Provedor indisponivel (HTTP $code).";else->"Falha HTTP $code."}
    fun httpError(code:Int,provider:String,model:String):String=if(code==404)"$provider nao encontrou o modelo $model (HTTP 404). Abra Chaves de API e escolha outro modelo." else httpError(code)
    fun selectModel(models:List<String>,chosen:String):String=chosen.takeIf{it in models}?:models.firstOrNull().orEmpty()
    fun mask(key:String)=if(key.isEmpty()) "" else "****"+key.takeLast(4)
}

enum class SetupStage { ROOTFS, NODE, LIBATOMIC, CLAUDE, DONE }
object SetupState {
    fun read(file:java.io.File):SetupStage=runCatching{SetupStage.valueOf(file.readText().trim())}.getOrDefault(SetupStage.ROOTFS)
    fun write(file:java.io.File,stage:SetupStage){file.parentFile?.mkdirs();file.writeText(stage.name)}
}

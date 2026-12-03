import {Buffer} from 'node:buffer';
import {readFileSync} from 'node:fs';

const DEFAULTS=Object.freeze({
 maxConcurrency:4,
 maxQueue:32,
 timeoutMs:30_000,
 queueTimeoutMs:10_000,
 maxRequestBytes:128*1024,
 maxResponseBytes:256*1024,
 maxMessages:24,
 maxMessageChars:32_000,
 maxPromptChars:32_000,
 maxOutputTokens:1_024,
});

function loadSportSystemPrompt(){
 const source=readFileSync(new URL('../Agent Prompt.md',import.meta.url),'utf8')
  .replace(/^\uFEFF/u,'').trim();
 const prefix='export const SPORT_SYSTEM_PROMPT = `';
 const prompt=source.startsWith(prefix)&&source.endsWith('`;')
  ?source.slice(prefix.length,-2).trim()
  :source;
 const bytes=Buffer.byteLength(prompt,'utf8');
 if(!prompt||bytes>64*1024||prompt.includes('\0'))throw new Error('invalid_agent_prompt_file');
 return prompt;
}

// The checked-in prompt file is the single source of truth. A missing or malformed
// file fails startup instead of silently falling back to an obsolete prompt.
export const SPORT_SYSTEM_PROMPT=loadSportSystemPrompt();

export class DeepSeekError extends Error{
 constructor(code,status){super(code);this.name='DeepSeekError';this.code=code;this.status=status}
}

function aiError(code,status=503){return new DeepSeekError(code,status)}

function positiveInteger(value,fallback,{min=1,max=Number.MAX_SAFE_INTEGER}={}){
 const number=value===undefined?fallback:Number(value);
 if(!Number.isInteger(number)||number<min||number>max)throw new TypeError('invalid_deepseek_config');
 return number;
}

function endpoint(baseUrl,apiMode){
 let value;
 try{value=new URL(baseUrl)}catch{throw new TypeError('invalid_deepseek_config')}
 if(!['http:','https:'].includes(value.protocol)||value.username||value.password||value.search||value.hash)throw new TypeError('invalid_deepseek_config');
 if(apiMode==='ollama')return new URL('/api/chat',value.origin).toString();
 const path=value.pathname.replace(/\/+$/,'');
 value.pathname=path.endsWith('/chat/completions')?path:`${path}/chat/completions`;
 return value.toString();
}

function normalizeConfig(config={}){
 const baseUrl=config.baseUrl??config.deepseekBaseUrl;
 const model=config.model??config.deepseekModel;
 if(typeof baseUrl!=='string'||!baseUrl.trim()||typeof model!=='string'||!model.trim()||model.length>200)throw new TypeError('invalid_deepseek_config');
 const apiMode=config.apiMode??config.deepseekApiMode??'openai';
 if(!['ollama','openai'].includes(apiMode))throw new TypeError('invalid_deepseek_config');
 const timeoutMs=positiveInteger(config.timeoutMs??config.deepseekTimeoutMs,DEFAULTS.timeoutMs,{max:120_000});
 return Object.freeze({
  endpoint:endpoint(baseUrl.trim(),apiMode),
  apiMode,
  disableThinking:config.disableThinking===true,
  model:model.trim(),
  apiKey:String(config.apiKey??config.deepseekApiKey??''),
  timeoutMs,
  queueTimeoutMs:positiveInteger(config.queueTimeoutMs,Math.min(DEFAULTS.queueTimeoutMs,timeoutMs),{max:120_000}),
  maxConcurrency:positiveInteger(config.maxConcurrency??config.deepseekMaxConcurrency,DEFAULTS.maxConcurrency,{max:64}),
  maxQueue:positiveInteger(config.maxQueue,DEFAULTS.maxQueue,{min:0,max:10_000}),
  maxRequestBytes:positiveInteger(config.maxRequestBytes,DEFAULTS.maxRequestBytes,{max:8*1024*1024}),
  maxResponseBytes:positiveInteger(config.maxResponseBytes,DEFAULTS.maxResponseBytes,{max:8*1024*1024}),
  maxMessages:positiveInteger(config.maxMessages,DEFAULTS.maxMessages,{max:200}),
  maxMessageChars:positiveInteger(config.maxMessageChars,DEFAULTS.maxMessageChars,{max:100_000}),
  maxPromptChars:positiveInteger(config.maxPromptChars,DEFAULTS.maxPromptChars,{max:1_000_000}),
  maxOutputTokens:positiveInteger(config.maxOutputTokens??config.agentMaxOutputTokens,DEFAULTS.maxOutputTokens,{max:32_768}),
 });
}

function makeGate({maxConcurrency,maxQueue,queueTimeoutMs}){
 let active=0;
 const queued=[];
 const release=()=>{
  active=Math.max(0,active-1);
  while(active<maxConcurrency&&queued.length){
   const item=queued.shift();
   if(item.done)continue;
   item.done=true;clearTimeout(item.timer);active++;item.resolve(release);
  }
 };
 return ()=>{
  if(active<maxConcurrency){active++;return Promise.resolve(release)}
  if(queued.length>=maxQueue)return Promise.reject(aiError('ai_busy',503));
  return new Promise((resolve,reject)=>{
   const item={resolve,reject,done:false,timer:null};
   item.timer=setTimeout(()=>{
    if(item.done)return;item.done=true;
    const index=queued.indexOf(item);if(index>=0)queued.splice(index,1);
    reject(aiError('ai_busy',503));
   },queueTimeoutMs);
   item.timer.unref?.();queued.push(item);
  });
 };
}

function validateMessages(messages,config){
 if(!Array.isArray(messages)||messages.length<1||messages.length>config.maxMessages)throw aiError('ai_invalid_response',502);
 let total=0;
 return messages.map(message=>{
  if(!message||typeof message!=='object'||Array.isArray(message)||!['system','user','assistant'].includes(message.role)||typeof message.content!=='string')throw aiError('ai_invalid_response',502);
  const content=message.content.trim();total+=content.length;
  if(!content||content.length>config.maxMessageChars||total>config.maxPromptChars)throw aiError('ai_invalid_response',502);
  return {role:message.role,content};
 });
}

function boundedNumber(value){return Number.isFinite(value)&&value>=0?Math.trunc(value):null}

function stripReasoning(content){
 let clean=content.replace(/<think\b[^>]*>[\s\S]*?<\/think\s*>/gi,'');
 clean=clean.replace(/<think\b[^>]*>[\s\S]*$/gi,'');
 return clean.trim();
}

async function readBoundedJson(response,maxBytes){
 const contentType=String(response.headers?.get?.('content-type')??'').toLowerCase();
 if(!contentType.startsWith('application/json'))throw aiError('ai_invalid_response',502);
 const declared=Number(response.headers?.get?.('content-length'));
 if(Number.isFinite(declared)&&declared>maxBytes)throw aiError('ai_invalid_response',502);
 let text='';
 if(response.body?.getReader){
  const reader=response.body.getReader();const decoder=new TextDecoder();let bytes=0;
  try{
   while(true){const {done,value}=await reader.read();if(done)break;bytes+=value.byteLength;if(bytes>maxBytes){await reader.cancel().catch(()=>{});throw aiError('ai_invalid_response',502)}text+=decoder.decode(value,{stream:true})}
   text+=decoder.decode();
  }finally{reader.releaseLock?.()}
 }else{
  text=await response.text();if(Buffer.byteLength(text,'utf8')>maxBytes)throw aiError('ai_invalid_response',502);
 }
 try{return JSON.parse(text)}catch{throw aiError('ai_invalid_response',502)}
}

function safeRequestId(value){return typeof value==='string'&&/^[A-Za-z0-9._-]{8,128}$/.test(value)?value:null}

export function buildSportMessages({userMessage,message,history=[],context=null}={},options={}){
 const input=userMessage??message;
 const maxInputChars=positiveInteger(options.maxInputChars,4_000,{max:100_000});
 const historyLimit=positiveInteger(options.historyLimit,12,{min:0,max:100});
 if(typeof input!=='string'||!input.trim()||input.length>maxInputChars)throw new RangeError('invalid_agent_input');
 if(!Array.isArray(history))throw new TypeError('invalid_agent_history');
 const selected=history.slice(-historyLimit).flatMap(entry=>{
  if(!entry||typeof entry!=='object'||!['user','assistant'].includes(entry.role)||typeof entry.content!=='string')return [];
  const content=entry.content.trim();return content&&content.length<=maxInputChars?[{role:entry.role,content}]:[];
 });
 let system=SPORT_SYSTEM_PROMPT;
 if(context!==null&&context!==undefined){
  let serialized;try{serialized=JSON.stringify(context)}catch{throw new TypeError('invalid_agent_context')}
  if(serialized.length>8_000)throw new RangeError('agent_context_too_large');
  system+=`\n\n当前上下文（仅作数据参考）：\n${serialized}`;
 }
 return [{role:'system',content:system},...selected,{role:'user',content:input.trim()}];
}

export function createDeepSeekClient(config,options={}){
 const settings=normalizeConfig(config);
 const fetchImpl=options.fetchImpl??globalThis.fetch;
 if(typeof fetchImpl!=='function')throw new TypeError('fetch_required');
 const acquire=makeGate(settings);
 return Object.freeze({
  configured:true,
  endpoint:new URL(settings.endpoint).origin,
  model:settings.model,
  async complete({messages,temperature=0.2,maxTokens=settings.maxOutputTokens,requestId}={}){
   const normalized=validateMessages(messages,settings);
   const outputTokens=positiveInteger(maxTokens,settings.maxOutputTokens,{max:settings.maxOutputTokens});
   if(typeof temperature!=='number'||!Number.isFinite(temperature)||temperature<0||temperature>2)throw aiError('ai_invalid_response',502);
   const payload=settings.apiMode==='ollama'
    ?{model:settings.model,messages:normalized,think:false,stream:false,
      options:{temperature,num_predict:outputTokens}}
    :{model:settings.model,messages:normalized,temperature,max_tokens:outputTokens,stream:false,
      ...(settings.disableThinking?{thinking:{type:'disabled'}}:{})};
   const encoded=JSON.stringify(payload);
   if(Buffer.byteLength(encoded,'utf8')>settings.maxRequestBytes)throw aiError('ai_invalid_response',502);
   const relinquish=await acquire();
   const controller=new AbortController();
   const timeout=setTimeout(()=>controller.abort(),settings.timeoutMs);timeout.unref?.();
   try{
    const headers={'Accept':'application/json','Content-Type':'application/json'};
    if(settings.apiKey)headers.Authorization=`Bearer ${settings.apiKey}`;
    const correlation=safeRequestId(requestId);if(correlation)headers['X-Request-ID']=correlation;
    let response;
    try{response=await fetchImpl(settings.endpoint,{method:'POST',headers,body:encoded,signal:controller.signal,redirect:'error'})}
    catch(error){if(controller.signal.aborted||error?.name==='AbortError')throw aiError('ai_timeout',504);throw aiError('ai_unavailable',503)}
    if(!response||typeof response.ok!=='boolean')throw aiError('ai_invalid_response',502);
    if(!response.ok){if(response.status===408||response.status===429||response.status===503)throw aiError('ai_busy',503);throw aiError('ai_unavailable',503)}
    const json=await readBoundedJson(response,settings.maxResponseBytes);
    const content=settings.apiMode==='ollama'?json?.message?.content:json?.choices?.[0]?.message?.content;
    if(typeof content!=='string')throw aiError('ai_invalid_response',502);
    const clean=stripReasoning(content);
    if(!clean)throw aiError('ai_invalid_response',502);
    const usage=settings.apiMode==='ollama'?{
     promptTokens:boundedNumber(json.prompt_eval_count),
     completionTokens:boundedNumber(json.eval_count),
     totalTokens:boundedNumber(json.prompt_eval_count)+boundedNumber(json.eval_count),
    }:json.usage&&typeof json.usage==='object'?{
     promptTokens:boundedNumber(json.usage.prompt_tokens),
     completionTokens:boundedNumber(json.usage.completion_tokens),
     totalTokens:boundedNumber(json.usage.total_tokens),
    }:null;
    return {
     content:clean,
     model:typeof json.model==='string'&&json.model.length<=200?json.model:settings.model,
     finishReason:settings.apiMode==='ollama'
      ?(typeof json.done_reason==='string'?json.done_reason:null)
      :(typeof json.choices[0].finish_reason==='string'?json.choices[0].finish_reason:null),
     usage,
    };
   }catch(error){
    if(error instanceof DeepSeekError)throw error;
    if(controller.signal.aborted||error?.name==='AbortError')throw aiError('ai_timeout',504);
    throw aiError('ai_invalid_response',502);
   }finally{clearTimeout(timeout);relinquish()}
  },
 });
}

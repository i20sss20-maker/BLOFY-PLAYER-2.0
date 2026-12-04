// Conversation history is in memory, tied to the active profile.
export function createChatContext(){
 let profile=null,turns=[];
 function select(key){if(key!==profile){profile=key;turns=[];}}
 return {select,clear(){turns=[];},previous(){return turns.slice(-2);},add(text){if(typeof text==="string"&&text.trim())turns=[...turns,text.trim().slice(0,160)].slice(-2);}};
}

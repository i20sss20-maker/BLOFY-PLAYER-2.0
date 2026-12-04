// Debounced focus-to-play uses the main player, not a second preview connection.
export function createFocusPreview({enabled,canPlay,play,delay=650,schedule=setTimeout,cancel=clearTimeout}){
 let timer=null,generation=0;
 function clear(){generation++;if(timer!==null)cancel(timer);timer=null;}
 function focus(item){clear();if(!enabled()||!canPlay(item))return;
  const epoch=generation;timer=schedule(()=>{timer=null;if(epoch===generation&&enabled()&&canPlay(item))play(item);},delay);
 }
 return {focus,clear};
}

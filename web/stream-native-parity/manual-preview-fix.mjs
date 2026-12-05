import {readFileSync} from 'node:fs';
// Web 56.0.5 materializes the previously deployed Railway transformation
// into app.js. Keep this entrypoint as a fail-closed release validation,
// not a second series of fragile textual rewrites.
const app=readFileSync('app.js','utf8');
new Function(app);
for(const required of [
 'Web 56.0.9-smart-rc1',
 'function retryRetiredPreview(',
 'function retireVodBeforeUpgrade(',
 'function liveHlsBufferBudget(',
 'liveMaxLatencyDurationCount:Infinity',
 'maxLiveSyncPlaybackRate:1',
 'liveBufferLatencyChasing:false',
 'document.hidden||intentionalPause',
 'function openSubtitleChoices(',
 'function showPlayerChoices('
])if(!app.includes(required))throw Error('Missing integrated release guard: '+required);
if(/liveLatencyCatchup\(|setLiveTimeshiftMode\(/.test(app))throw Error('Live timeshift/catchup must remain disabled');
console.log('Integrated Web 56.0.5 release source verified');

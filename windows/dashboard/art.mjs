const paths={
fleetPhone:'M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2zM10 5h4m-3 14h2',
today:'M5 3.5h14q2 0 2 2v13q0 2-2 2H5q-2 0-2-2v-13q0-2 2-2z M7 2v4m10-4v4M3 9h18m-13 6 2.5 2.5 5-5',
book:'M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14',
device:'M11 17H4q-2 0-2-2V6q0-2 2-2h13q2 0 2 2v1 M6 20h5m-2-3v3 M15 10h6q1 0 1 1v9q0 1-1 1h-6q-1 0-1-1v-9q0-1 1-1z M18 18.5h.2',
chat:'M21 11a9 8.5 0 0 1-9 8.5c-1.4 0-2.6-.2-3.8-.7L3 21l1.5-5A9 8.5 0 1 1 21 11z M8 11h.2m3.7 0h.2m3.7 0h.2',
settings:'M4 6h11m4 0h1M4 12h2m4 0h10M4 18h9m4 0h3M19 6a2 2 0 1 1-4 0 2 2 0 1 1 4 0M10 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0M17 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
pen:'M14 5 19 10M4 20l5-1L21 7q1-1 0-2l-2-2q-1-1-2 0L5 15zM13 20h8',plus:'M5 12h14M12 5v14',check:'m5 12 5 5 9-10',arrow:'m9 6 6 6-6 6',back:'m14 5-7 7 7 7',
tick:'M4 5h15v15H4zM8 12l3 3 6-7',clock:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 7v5l3 2',
moon:'M20 15A9 9 0 0 1 9 3a9.2 9.2 0 1 0 11 12z M17 3v6m-3-3h6',
sun:'M17 12a5 5 0 1 0-10 0 5 5 0 1 0 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1',
history:'M3 11a9 9 0 1 1 2 7M3 5v6h6m3-4v5l3 2',
up:'M12 20V4m-7 7 7-7 7 7',clip:'M7 12 15 4a4 4 0 0 1 6 6L11 20a6 6 0 0 1-8-9l9-9m5 6-9 9a2 2 0 0 1-3-3l9-9',
lock:'M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2M8 10V7a4 4 0 1 1 8 0v3m-4 4v3',
pin:'M16 3l5 5-4 2-4 7-6-6 7-4zM4 20l6-6',
spark:'M10 4Q11 12 18 13Q11 14 10 22Q9 14 2 13Q9 12 10 4zM19 2v6m-3-3h6',
home:'M2 11 12 2l10 9M5 9v12h14V9M10 21v-7h4v7',
bolt:'M14 2 5 14h6l-1 8 9-12h-6z', down:'m6 9 6 6 6-6',more:'M4 12h.5m7.5 0h.5m7.5 0h.5',
};
const i=(n,size=20)=>`<svg aria-hidden="true" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${n==='more'?3.4:1.75}" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[n]}"/></svg>`;
const brand=`<b class="brand"><svg width="35" height="35" viewBox="0 0 40 40" fill="none"><g stroke="var(--teal)" stroke-width="3.8" stroke-linecap="round"><path d="M35 20A15 15 0 1 1 20 5"/><path d="M28 20A8 8 0 1 1 20 12"/></g><circle cx="20" cy="20" r="3" fill="var(--teal)"/><path d="M31 1Q32 9 39 9Q32 10 31 17Q30 10 23 9Q30 8 31 1" fill="var(--gold)"/></svg>回响<span>EchoDot</span></b>`;
function field(){
 let lines='';
 for(let j=0;j<39;j++){
 const y=j*2.6;
 lines+=`<path d="M-10 ${120+y} C 134 ${145-y*.6} 155 ${36+y*1.75} 331 ${81+y} S 531 ${-18+y*1.5} 695 ${52+y*.58} S 881 ${11+y} 1015 ${-3+y*1.8}"/>`;
 }
 return `<svg class="field" aria-hidden="true" viewBox="0 0 1000 180" preserveAspectRatio="none"><defs><linearGradient id="wave"><stop stop-color="var(--teal)" stop-opacity="0"/><stop offset=".5" stop-color="var(--teal)" stop-opacity=".32"/><stop offset="1" stop-color="var(--teal)" stop-opacity=".64"/></linearGradient><linearGradient id="disc" x2="0" y2="1"><stop stop-color="var(--gold)"/><stop offset="1" stop-color="var(--gold)" stop-opacity="0"/></linearGradient></defs>
 <circle cx="666" cy="89" r="55" fill="url(#disc)" opacity=".82"/>
 <g stroke="var(--gold)" fill="none" opacity=".7"><circle cx="666" cy="89" r="65" stroke-dasharray="1 6"/><ellipse cx="666" cy="89" rx="145" ry="31" transform="rotate(-18 666 89)"/></g>
 <g stroke="url(#wave)" stroke-width="1" fill="none">${lines}</g>
 <g fill="var(--gold)"><circle cx="784" cy="35" r="4"/><path d="M497 27q1 10 10 11-9 1-10 11-1-10-10-11 9-1 10-11M867 60q1 7 7 8-6 1-7 8-1-7-7-8 6-1 7-8"/></g>
 </svg>`;
}
function hw(phone){
return `<svg width="80" height="58" viewBox="0 0 96 68" aria-hidden="true"><defs><linearGradient id="d${+phone}" x2=".2" y2="1"><stop stop-color="#d6edeb"/><stop offset=".7" stop-color="${phone?'#b3badd':'#83c0be'}"/><stop offset="1" stop-color="#487583"/></linearGradient></defs>${phone?`<rect x="33" y="2" width="31" height="63" rx="7" fill="#334d5c"/><rect x="35.3" y="4.3" width="26.4" height="58.4" rx="5" fill="url(#d1)"/><circle cx="48" cy="7" r="1.5" fill="#284250"/><circle cx="52" cy="26" r="6" fill="#fff1cd"/><path fill="#636f9b" d="M35 34q10-9 27 7v14H35"/><path fill="#435778" d="M35 51q12-15 27-15v21H35"/><path stroke="#f5ffff" stroke-width="1.8" stroke-linecap="round" d="M43 59h11"/>`:`<rect x="10" y="7" width="76" height="48" rx="5" fill="#304957"/><path fill="url(#d0)" d="M13 10h70v41H13z"/><circle cx="61" cy="27" r="9" fill="#ffedc8"/><path fill="#75a4a9" d="M13 31q15-5 35 5t35-5v20H13"/><path fill="#407989" d="M13 44q25-12 40-5t30 0v12H13"/><path fill="#2b5363" d="M13 49q14 0 38-6t32 4v4H13"/><path fill="#94acb4" d="M2 55h92l-6 5H8z"/><path fill="#3d5c67" d="M37 55h22l-3 2H40z"/>`}</svg>`;
}

export {paths,i,brand,field,hw};

'use strict';
const $ = s => document.querySelector(s);
const view = $('#view'), dialog = $('dialog'), edit = $('#edit');
const esc = x => String(x ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;').replaceAll('>','&gt;');
const money = x => new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(x);
const date = x => new Date(x).toLocaleString('en-IN',{timeZone:'Asia/Kolkata',dateStyle:'medium',timeStyle:'short'});
const btn = (label,action,primary=false) => `<button type="button" data-do="${action}" class="${primary?'primary':''}">${label}</button>`;
const icons = {
 Overview:'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
 Customers:'M16 21v-2a7 6 0 0 0-14 0v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M17 4q6 3 0 6 M18 14q4 1 4 7',
 Accounts:'M2 9l10-6 10 6H2 M5 12v6m7-6v6m7-6v6M2 21h20',
 History:'M3 10a9 9 0 1 1 1 7 M3 4v6h6 M12 7v5l4 2',
 Ledger:'M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14',
 Audit:'M12 2l9 4v6q0 6-9 10-9-4-9-10V6z M8 12l3 3 5-6'
};
let admin, me, selected, screen='Overview', page=0, filters={}, generation=0, busy=false;
function notice(message='',bad=false){
 $('#notice').textContent=message;
 $('#notice').className=bad?'bad':'';
}
async function api(path,body,key){
 const headers={Accept:'application/json'};
 if(body){
   const csrf=await api('/auth/csrf');
   headers[csrf.headerName]=csrf.token;
   headers['Content-Type']='application/json';
   if(key) headers['Idempotency-Key']=key;
 }
 const r=await fetch(path==='/logout'?path:'/api/v1'+path,{
   method:body?'POST':'GET',headers,body:body?JSON.stringify(body):undefined,cache:'no-store'
 });
 if(path==='/logout' && r.ok){location.replace('/login?logout');return;}
 if(r.status===401 || r.redirected){location.replace('/login');throw Error('Sign in again.');}
 if(!r.ok){
   const data=await r.json().catch(()=>({}));
   throw Object.assign(Error(problem(data,r.status)),{status:r.status});
 }
 return r.json();
}
function table(head,rows,empty='No matching records'){
 if(!rows.length) return `<div class="empty muted">${empty}</div>`;
 return `<div class="scroll"><table><thead><tr>${head.map(x=>`<th>${x}</th>`).join('')}</tr></thead>
 <tbody>${rows.map(r=>'<tr>'+r.map(x=>`<td>${x}</td>`).join('')+'</tr>').join('')}</tbody></table></div>`;
}
function pager(data){
 return `<div class="row spread"><button data-do="prev" ${page?'':'disabled'}>← Previous</button>
 Page ${page+1}<button data-do="next" ${data.hasNext?'':'disabled'}>Next →</button></div>`;
}
function problem(data,status){
 if(data.code==='INSUFFICIENT_FUNDS' && data.availableBalance!=null)
   return 'Insufficient balance. Available at time of request: '+money(data.availableBalance)+'. Enter a smaller amount.';
 if(status===403)return 'Access denied. Sign in again and check your permissions.';
 return data.detail || data.message || 'Request failed ('+status+')';
}
const reference = id => 'LC-'+String(id).padStart(8,'0');
const mask = number => '•••• '+String(number).slice(-4);
function movement(r){
 if(r.type==='DEPOSIT')return 'Cash deposit';
 if(r.type==='WITHDRAWAL')return 'Cash withdrawal';
 const party=r.counterpartyName || 'Customer';
 return (r.side==='CREDIT'?'From ':'To ')+party+(r.counterpartyLast4?' · '+mask(r.counterpartyLast4):'');
}
function historyTable(rows){
 return table(['Receipt','Description','Date · IST','Amount','Balance'],rows.map(r=>[
   `<button type="button" data-do="receipt" data-row="${esc(JSON.stringify(r))}">${reference(r.paymentId)}</button>`,
   esc(movement(r)),date(r.createdAt),
   r.side==='CREDIT'?`<b class="credit">+ ${money(r.amount)}</b>`:'− '+money(r.amount),money(r.runningBalance)
 ]),'No transactions yet for this selection.');
}
function showReceipt(r){
 const incoming=r.side==='CREDIT';
 const fields=[
   ['Reference',reference(r.paymentId)],['Account',selected.fullName+' · '+mask(selected.accountNumber)],
   ['Type',r.type==='TRANSFER'?(incoming?'Transfer received':'Transfer sent'):movement(r)],
   ['Date (IST)',date(r.createdAt)],['Balance after posting',money(r.runningBalance)]
 ];
 if(r.type==='TRANSFER')fields.splice(3,0,['Counterparty',movement(r)]);
 $('#title').textContent='Payment receipt';
 alertBox.textContent='';
 edit.innerHTML=`<div class="receipt"><small>LedgerCore · Simulated payment</small>
 <h2>${incoming?'+':'−'} ${money(r.amount)}</h2><span class="tag">Posted</span>
 <dl>${fields.map(([name,value])=>`<dt>${name}</dt><dd>${esc(value)}</dd>`).join('')}</dl></div>
 <div class="row">${admin?btn('Ledger','trace:'+r.paymentId):''}${btn('Print','print')}${btn('Close','cancel',true)}</div>`;
 edit.onsubmit=e=>e.preventDefault();
 dialog.showModal();
}
const waves=`<svg viewBox="0 0 400 260" fill="none" stroke="#74fada" stroke-width=".75" aria-hidden="true">
 ${Array.from({length:35},(_,i)=>`<path d="M 0 ${330-i*2} C 260 ${130+i*5}, 270 ${370-i*8}, 440 ${i*7-70}"/>`).join('')}</svg>`;
function recent(rows){
 if(!rows.length)return '<div class="empty muted">No payments on this account yet.</div>';
 return rows.slice(0,5).map(r=>{
   const plus=r.side==='CREDIT';
   return `<button class="activity" data-do="receipt" data-row="${esc(JSON.stringify(r))}">
    <span class="arrow ${plus?'in':''}">${plus?'↙':'↗'}</span>
    <span>${esc(movement(r))}<p>${date(r.createdAt)} IST · ${reference(r.paymentId)}</p></span>
    <b class="${plus?'credit':''}">${plus?'+':'−'} ${money(r.amount)}</b><span>›</span></button>`;
 }).join('');
}
function cashFlow(s){
 const bars=[['Deposits',s.deposits],['Withdrawals',s.withdrawals],['Transfers in',s.transfersIn],['Transfers out',s.transfersOut]];
 const max=Math.max(1,...bars.map(x=>Number(x[1])));
 return `<article class="flow"><div class="row spread"><h2>Cash flow</h2><small>All time</small></div>
 ${bars.map(([k,v],i)=>`<div class="row spread">${k}<b>${money(v)}</b></div><meter aria-label="${k}" class="${i%2?'out':''}" value="${Number(v)}" max="${max}"></meter>`).join('')}
 <div class="row spread reconciliation"><span class="tag ${s.reconciled?'':'bad'}">${s.reconciled?'Ledger matched':'Mismatch'}</span><p>Ledger · ${money(s.ledgerBalance)}</p></div></article>`;
}
function trend(items){
 const rows=[...items].reverse();
 if(rows.length<2)return '<p>Your balance chart appears after two payments.</p>';
 const values=rows.map(r=>Number(r.runningBalance));
 const hi=Math.max(...values),lo=Math.min(...values);
 const points=values.map((v,i)=>[8+384*i/(rows.length-1),hi===lo?64:116-100*(v-lo)/(hi-lo)]);
 const path=points.map(([x,y],i)=> (i?'L':'M')+x+' '+y).join(' ');
 return `<svg class="trend" viewBox="0 0 400 137" role="img" aria-label="Balance after each of the latest ${rows.length} payments, oldest first">
 <defs><linearGradient id="wash" x2="0" y2="1"><stop stop-color="#24bb95" stop-opacity=".32"/><stop offset="1" stop-color="#24bb95" stop-opacity="0"/></linearGradient></defs>
 <path d="M8 16H392M8 66H392M8 116H392" stroke="#dce6e4" stroke-dasharray="4 4"/>
 <path d="${path} L392 136 H8Z" fill="url(#wash)"/>
 <path d="${path}" fill="none" stroke="#00836e" stroke-width="3" stroke-linejoin="round"/>
 ${points.map(([x,y],i)=>`<circle cx="${x}" cy="${y}" r="5" fill="white" stroke="#00836e" stroke-width="3"><title>${reference(rows[i].paymentId)} · ${money(values[i])}</title></circle>`).join('')}</svg>
 <div class="row spread"><p>Low · ${money(lo)}</p><p>High · ${money(hi)}</p></div>`;
}
function accountCard(a,s){
 return `<article class="hero">${waves}
 <div class="row spread"><div><small>${admin?'Selected account':'Personal account'}</small>
 <h2>${esc(a.fullName)}</h2></div>${btn('Switch ↗','Accounts')}</div>
 <div><p>Account balance · INR</p><div class="row"><b id="balance">${money(s.balance)}</b>
 <button class="hide" data-do="privacy" aria-controls="balance">Hide</button></div>
 <p>${esc(mask(a.accountNumber))} &nbsp; · &nbsp; ID ${a.accountId} &nbsp; · &nbsp; ${esc(a.status)}</p></div>
 <div class="row">${admin?btn('+ Deposit','Deposit',true):btn('Transfer ↗','Transfer',true)+btn('Withdraw','Withdraw')}
 ${btn('Details','details')}</div></article>`;
}
function operations(t){
 const cards=[['Customers',t.customers,'Customers'],['Accounts',t.accounts,'Accounts'],
 ['Customer funds',money(t.balance),'Accounts'],['Payments',t.payments,'Ledger']];
 return `<div class="metrics">${cards.map(([k,v,target])=>`<button data-do="${target}"><span>${k} ↗</span><b>${v}</b></button>`).join('')}</div>
 <div class="row tools">${btn('+ New customer','new',true)}${btn('Find account','Accounts')}${btn('Inspect ledger','Ledger')}${btn('Audit trail','Audit')}</div>`;
}
async function overview(){
 const a=selected;
 const t=admin?await api('/overview'):null;
 const top=t?operations(t):'';
 if(!a)return top+`<section class="empty"><h2>${admin?'Ready to open an account?':'No accounts linked yet'}</h2>
 <p>${admin?'Register a customer or choose an existing profile to open an account.':'Ask the administrator to open an account for your login.'}</p>
 ${admin?btn('Browse customers','Customers'):''}</section>`;
 const root='/accounts/'+a.accountId;
 const [s,h]=await Promise.all([api(root+'/summary'),api(root+'/transactions?size=12')]);
 const chart=`<article class="chart"><small>Balance after posting</small><h2>Balance trend</h2>
 <p>${h.items.length?'Latest '+h.items.length+' payments · oldest first':'No payments yet'}</p>${trend(h.items)}</article>`;
 const activity=`<article class="list"><div class="row spread"><h2>Recent activity</h2>${btn('All history →','History')}</div>${recent(h.items)}</article>`;
 return top+`<div class="pair">${accountCard(a,s)}${admin?cashFlow(s):chart}</div>
 <div class="pair">${activity}${admin?chart:cashFlow(s)}</div>`;
}
async function listing(){
 const params=new URLSearchParams(filters);
 const submit='<button class="primary">Apply</button>'+btn('Clear','clear')+'</form>';
 if(screen==='History'){
   if(!selected) return '<section>Choose an account first. '+btn('Accounts','Accounts')+'</section>';
   const base='/accounts/'+selected.accountId;
   const [h,total]=await Promise.all([api(base+'/transactions?size=10&page='+page+'&'+params),api(base+'/transaction-total?'+params)]);
   return `<section><div class="row spread"><h2>${esc(selected.fullName)} · ID ${selected.accountId}</h2>${btn('Switch account','Accounts')}</div>
   <form class="row"><label>Payment type<select name="type"><option value="">All types</option>
   ${['DEPOSIT','WITHDRAWAL','TRANSFER'].map(t=>`<option ${filters.type===t?'selected':''}>${t}</option>`).join('')}</select></label>
   <label>From<input type="date" name="from" value="${esc(filters.from)}"></label>
   <label>Before (exclusive)<input type="date" name="until" value="${esc(filters.until)}"></label>${submit}
   Gross amount · <b>${money(total.grossAmount)}</b>${historyTable(h.items)}${pager(h)}</section>`;
 }
 const log=['Ledger','Audit'].includes(screen);
 const data=await api('/'+screen.toLowerCase()+'?page='+page+'&size=10&'+params);
 const rows=data.items;
 let result;
 if(screen==='Customers') result=table(['ID','Customer','Email','Access',''],rows.map(c=>[
   c.customerId,esc(c.fullName),esc(c.email),c.linked?'Linked':btn('Create login','login:'+c.customerId),btn('Open account','open:'+c.customerId)]));
 if(screen==='Accounts') result=table(['ID','Account','Customer','Status','Balance',''],rows.map(a=>[
   a.accountId,esc(mask(a.accountNumber)),esc(a.fullName),esc(a.status),money(a.balance),btn('Select →','select:'+a.accountId)]));
 if(screen==='Ledger') result=table(['Entry','Payment','Account','Date · IST','Side','Amount'],rows.map(e=>[
   e.entryId,e.paymentId,e.accountId,date(e.createdAt),esc(e.side),money(e.amount)]));
 if(screen==='Audit') result=table(['Event ID','User ID','Payment','Event','Date · IST'],rows.map(e=>[
   e.auditId,e.userId,e.paymentId??'—',esc(e.eventType),date(e.createdAt)]));
 return `<section><form class="row">${log?`<label>Payment ID<input type="number" min="1" name="paymentId" value="${esc(filters.paymentId)}"></label>`:
 `<label>Search by name, ID or ${screen==='Customers'?'email':'account number'}<input name="q" maxlength="254" value="${esc(filters.q)}"></label>`}${submit}
 ${screen==='Customers'?btn('+ New customer','new',true):''}${result}${pager(data)}</section>`;
}
async function render(){
 const gen=++generation;
 $('h1').textContent=screen==='Overview'?(admin?'Bank operations':'Hello, '+me.username):screen;
 $('#date').textContent=date(Date.now())+' IST';
 $('nav').innerHTML=Object.keys(icons).filter(k=>admin||['Overview','Accounts','History'].includes(k)).map(k=>
 `<button aria-current="${screen===k?'page':'false'}" class="${screen===k?'active':''}" data-do="${k}"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${icons[k]}"/></svg>${k}</button>`).join('');
 view.textContent='Loading…';
 try{
   if(!selected){
     const list=await api('/accounts');
     if(gen!==generation)return;
     selected=list.items[0];
   }
   const html=await (screen==='Overview'?overview():listing());
   if(gen===generation)view.innerHTML=html;
 }catch(e){
   if(gen===generation){view.innerHTML=btn('Reset view','clear');notice(e.message,true);}
 }
}
function go(name,query={}){
 screen=name;page=0;filters=query;render();
}
view.onsubmit=e=>{
 e.preventDefault();
 go(screen,Object.fromEntries([...new FormData(e.target)].filter(([,v])=>v)));
};

const alertBox=$('[role=alert]');
dialog.oncancel=e=>{if(busy)e.preventDefault();};
dialog.onclose=()=>{edit.reset();edit.innerHTML='';edit.onsubmit=null;};
function modal(title,fields,submit,action){
 $('#title').textContent=title;
 alertBox.textContent='';
 edit.innerHTML=fields+`<div class="row">${btn('Cancel','cancel')}<button class="primary">${submit}</button></div>`;
 edit.onsubmit=async e=>{
   e.preventDefault();
   if(busy)return;
   busy=true;
   alertBox.textContent='';
   const buttons=[...edit.querySelectorAll('button')];
   buttons.forEach(b=>b.disabled=true);
   try{await action(Object.fromEntries(new FormData(edit)));}
   catch(err){alertBox.textContent=err.message;}
   finally{busy=false;buttons.forEach(b=>b.disabled=false);}
 };
 if(!dialog.open)dialog.showModal();
 edit.querySelector('input,button').focus();
}
function success(message,name=screen,query={}){
 dialog.close();notice(message);go(name,query);
}
function manage(action,id){
 if(action==='new')modal('Register customer',
   '<label>Full name<input name="fullName" required></label><label>Email<input name="email" type="email" required></label>',
   'Register',async data=>{
     const c=await api('/customers',data);
     success('Customer #'+c.customerId+' registered. Create a login and open an account.','Customers',{q:c.email});
   });
 if(action==='login')modal('Create login · Customer #'+id,
   '<label>Username<input name="username" required pattern="[a-z0-9][a-z0-9._\\-]{2,79}" autocomplete="off"></label><label>Password · 15–128 characters<input name="password" type="password" autocomplete="new-password" minlength="15" maxlength="128" required></label>',
   'Create login',async data=>{
     await api('/customers/'+id+'/login',data);success('Login created.','Customers',filters);
   });
 if(action==='open')modal('Open account',`<p>Create a new INR account for customer #${id}?</p>`,'Open account',async()=>{
   const a=await api('/accounts',{customerId:id});
   selected=null;
   success('Account #'+a.accountId+' opened.','Overview');
 });
}
const endpoints={Transfer:'/transfers',Withdraw:'/withdrawals',Deposit:'/deposits'};
const storageKey=()=> 'ledgercore.pending.'+me.username;
function payment(action){
 const pending=sessionStorage.getItem(storageKey());
 if(pending)return review(JSON.parse(pending));
 const id=selected.accountId;
 modal(action,`<p>${esc(selected.fullName)} · Account #${id}</p>
 ${action==='Transfer'?'<label>Destination account ID<input type="number" min="1" name="dest" required></label>':''}
 <label>Amount in INR<input name="amount" inputmode="decimal" pattern="[0-9]{1,12}([.][0-9]{1,2})?" required></label>`,
 'Review',data=>{
   const amount=Number(data.amount), dest=Number(data.dest);
   if(!(amount>0))throw Error('Enter a positive amount.');
   if(action==='Transfer' && dest===id)throw Error('You cannot transfer money to the same account.');
   if(action==='Transfer' && (!Number.isSafeInteger(dest)||dest<1))throw Error('Enter a positive destination account ID.');
   const body=action==='Transfer'?{sourceAccountId:id,destinationAccountId:dest,amount}:{accountId:id,amount};
   review({action,body,key:crypto.randomUUID()});
 });
}
function review(intent){
 const {action,body,key}=intent;
 const pending=!!sessionStorage.getItem(storageKey());
 modal(pending?'Unconfirmed payment':'Review payment',
 `<p>${esc(action)} · ${action==="Deposit"?"To":"From"} account #${esc(body.accountId??body.sourceAccountId)}
 ${body.destinationAccountId?' → To account #'+esc(body.destinationAccountId):''}</p><h2>${money(body.amount)}</h2>
 ${pending?'<p>Check history first. Retry uses the original payment key.</p>':''}`,
 pending?'Retry same payment':'Confirm',async()=>{
   sessionStorage.setItem(storageKey(),JSON.stringify(intent));
   let receipt;
   try{receipt=await api(endpoints[action],body,key);}
   catch(err){
     if(err.status>=400 && err.status<500 && err.status!==401 && err.status!==403){
       sessionStorage.removeItem(storageKey());
       modal('Payment declined',`<p>${esc(err.message)}</p>`,'Done',()=>dialog.close());
       return;
     }
     throw Error('Outcome unknown. Check history or retry with this same key.');
   }
   sessionStorage.removeItem(storageKey());
   success(reference(receipt.paymentId)+' · '+receipt.type+' · '+money(receipt.amount)+' confirmed.','Overview');
 });
}
document.addEventListener('click',async e=>{
 const button=e.target.closest('[data-do]');
 if(!button||busy)return;
 const [action,value]=button.dataset.do.split(':');
 const id=Number(value);
 notice();
 try{
   if(action==='cancel')return dialog.close();
   if(action==='privacy'){
     const balance=$('#balance');
     balance.hidden=!balance.hidden;
     button.textContent=balance.hidden?'Show balance':'Hide';
     return;
   }
   if(action==='details'){
     const a=selected;
     modal('Account details',`<p>${esc(a.fullName)} · ${esc(a.status)}</p>
       <label>Account number<input readonly value="${esc(a.accountNumber)}"></label>
       <p>Use account ID <b>${a.accountId}</b> to receive transfers in this sandbox.</p>`,
       'Copy ID',async()=>{
         await navigator.clipboard.writeText(String(a.accountId));
         dialog.close();notice('Account ID copied.');
       });
     return;
   }
   if(action==='logout')return await api('/logout',{});
   if(action==='refresh')return me?render():location.reload();
   if(Object.hasOwn(icons,action))return go(action);
   if(action==='clear')return go(screen);
   if(action==='receipt')return showReceipt(JSON.parse(button.dataset.row));
   if(action==='print')return window.print();
   if(action==='trace'){dialog.close();return go('Ledger',{paymentId:id});}
   if(action==='prev'||action==='next'){page+=action==='next'?1:-1;return render();}
   if(action==='select'){
     const gen=++generation;
     const list=await api('/accounts?q='+id);
     if(gen!==generation)return;
     selected=list.items.find(a=>a.accountId===id);
     if(!selected)throw Error('Account unavailable.');
     return go('Overview');
   }
   if(Object.hasOwn(endpoints,action))return payment(action);
   manage(action,id);
 }catch(err){notice(err.message,true);}
});
window.addEventListener('pageshow',e=>{if(e.persisted)location.reload();});
async function start(){
 me=await api('/auth/me');
 admin=me.roles.includes('ROLE_ADMIN');
 document.body.className=admin?'ops':'personal';
 $('#workspace').textContent=admin?'Operations':'Personal';
 $('#avatar').textContent=me.username.slice(0,1).toUpperCase();
 $('#identity').textContent=me.username;
 $('#role').textContent=(admin?'Administrator':'Customer')+' · Sandbox';
 if(sessionStorage.getItem(storageKey()))notice('Unconfirmed payment. Check history, then use a payment button to review the pending request.');
 await render();
}
start().catch(e=>{view.textContent='';notice(e.message,true);});

document.querySelectorAll('[data-confirm]').forEach(f=>f.addEventListener('submit',e=>{if(!confirm(f.dataset.confirm))e.preventDefault()}));
document.querySelectorAll('[data-page]').forEach(b=>b.addEventListener('click',()=>{const url=new URL(location.href);url.searchParams.set('page',b.dataset.page);location.assign(url)}));
document.querySelectorAll('[data-back]').forEach(b=>b.addEventListener('click',()=>history.length>1?history.back():location.assign('/')));

const siteHeader = document.querySelector('[data-site-header]');
if (siteHeader) {
  const accountMenu = siteHeader.querySelector('[data-site-account]');
  const workspaceMenu = siteHeader.querySelector('[data-site-workspace]');
  if (workspaceMenu) {
    const compact = window.matchMedia('(max-width: 920px)');
    const syncWorkspace = () => { workspaceMenu.open = !compact.matches; };
    compact.addEventListener('change', syncWorkspace);
    syncWorkspace();

    document.addEventListener('click', event => {
      if (accountMenu.open && !accountMenu.contains(event.target)) accountMenu.open = false;
      if (compact.matches && workspaceMenu.open && !workspaceMenu.contains(event.target)) {
        workspaceMenu.open = false;
      }
    });
    siteHeader.addEventListener('keydown', event => {
      if (event.key !== 'Escape') return;
      const menu = event.target.closest('[data-site-account], [data-site-workspace]');
      if (!menu?.open || (menu === workspaceMenu && !compact.matches)) return;
      menu.open = false;
      menu.querySelector('summary').focus();
    });
  }
}

const geo=document.querySelector('[data-geocoder]');if(geo){
  const query=geo.querySelector('[data-place-query]'),search=geo.querySelector('[data-place-search]'),status=geo.querySelector('[data-place-status]'),results=geo.querySelector('[data-place-results]'),label=geo.querySelector('[data-place-label]'),lat=geo.querySelector('[data-center-lat]'),lon=geo.querySelector('[data-center-lon]'),confirmed=geo.querySelector('[data-location-confirmed]');
  function clearSelection(){label.value='';lat.value='';lon.value='';confirmed.value=''}
  query.addEventListener('input',clearSelection);
  async function findPlaces(){results.replaceChildren();if(geo.dataset.enabled!=='true'){status.textContent='Dịch vụ tìm địa điểm chưa được cấu hình.';return}const text=query.value.trim();if(text.length<3){status.textContent='Nhập ít nhất 3 ký tự để tìm địa điểm.';return}search.disabled=true;status.textContent='Đang tìm địa điểm…';try{const response=await fetch(`/api/geocoding/locations?q=${encodeURIComponent(text)}`,{headers:{Accept:'application/json'},signal:AbortSignal.timeout(12000)});const data=await response.json();if(!response.ok)throw new Error(data.error||'Dịch vụ tìm địa điểm đang gặp lỗi.');if(!data.length){status.textContent='Không tìm thấy địa điểm. Thử nhập tên cụ thể hơn.';return}status.textContent='Chọn đúng địa điểm trong danh sách để xác nhận:';for(const place of data){const button=document.createElement('button');button.type='button';button.className='secondary';button.textContent=`${place.label} — Chọn địa điểm này`;button.addEventListener('click',()=>{label.value=place.label;lat.value=place.latitude;lon.value=place.longitude;confirmed.value='true';status.textContent='Đã xác nhận địa điểm. Hãy chọn bán kính rồi áp dụng bộ lọc.';results.replaceChildren()});results.append(button)}}catch(error){status.textContent=error.message||'Không kết nối được dịch vụ tìm địa điểm. Vui lòng thử lại.'}finally{search.disabled=false}}
  search.addEventListener('click',findPlaces);query.addEventListener('keydown',event=>{if(event.key==='Enter'){event.preventDefault();findPlaces()}})
}
const search=document.querySelector('[data-table-search]');if(search)search.addEventListener('input',()=>{document.querySelectorAll('tbody tr').forEach(r=>r.hidden=!r.textContent.toLocaleLowerCase('vi').includes(search.value.toLocaleLowerCase('vi')))});
const files=document.getElementById('room-files');if(files){let urls=[];files.addEventListener('change',()=>{urls.forEach(URL.revokeObjectURL);urls=[];const out=document.getElementById('file-preview');out.replaceChildren();for(const f of files.files){if(!['image/jpeg','image/png'].includes(f.type))continue;const img=document.createElement('img');img.alt='Ảnh xem trước';img.src=URL.createObjectURL(f);urls.push(img.src);out.append(img)}})}
const chatForm=document.getElementById('chat-form');if(chatForm){
  const messages=document.getElementById('chat-messages'),input=document.getElementById('chat-question'),submit=chatForm.querySelector('button[type=submit]'),history=[];
  function addMessage(role,text,rooms=[]){const item=document.createElement('div');item.className='chat-message '+role;const body=document.createElement('span');body.textContent=text;item.append(body);for(const room of rooms){if(!Number.isSafeInteger(room.id)||room.url!==`/rooms/${room.id}`)continue;const link=document.createElement('a');link.href=room.url;link.textContent=room.title;item.append(link)}messages.append(item);messages.scrollTop=messages.scrollHeight}
  document.getElementById('chat-clear').addEventListener('click',()=>{history.length=0;messages.replaceChildren();input.focus()});
  chatForm.addEventListener('submit',async e=>{e.preventDefault();const question=input.value.trim();if(!question||submit.disabled)return;submit.disabled=true;input.value='';addMessage('user',question);try{
    const token=document.querySelector('meta[name="_csrf"]'),header=document.querySelector('meta[name="_csrf_header"]');
    const response=await fetch('/api/chat',{method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/json',[header.content]:token.content},body:JSON.stringify({question,history}),signal:AbortSignal.timeout(20000)});
    const result=await response.json();if(!response.ok)throw new Error(result.error||'Không thể kết nối chatbot.');
    addMessage('assistant',result.answer,result.rooms);history.push({role:'user',content:question},{role:'assistant',content:result.answer});if(history.length>8)history.splice(0,2)
  }catch(error){addMessage('assistant',error.message||'Không thể kết nối chatbot. Vui lòng thử lại.')}finally{submit.disabled=false;input.focus()}})
}

document.querySelectorAll('form[data-reading-url]').forEach(form => {
  const room = form.elements.tenancyId;
  const period = form.elements.period;
  const mode = form.elements.advanceBilling;
  const start = form.elements.electricityStart;
  const status = form.querySelector('[data-reading-status]');
  if (!period || !mode || !start || !status || !form.dataset.readingUrl) return;
  let pending;
  let manualMode = false;
  const meterFields = [start, form.elements.electricityEnd, form.elements.waterStart, form.elements.waterEnd];

  function resetMeterFields() {
    if (start.readOnly) meterFields.forEach(input => { input.value = ''; });
    meterFields.forEach(input => { input.readOnly = false; });
  }

  async function suggestReading(inheritMode) {
    pending?.abort();
    status.textContent = '';
    if (!period.value || (room && !room.value)) return;
    const request = new AbortController();
    pending = request;
    const url = new URL(form.dataset.readingUrl, location.href);
    if (room) url.searchParams.set('tenancyId', room.value);
    url.searchParams.set('period', period.value);
    if (!inheritMode) url.searchParams.set('advanceBilling', mode.value);
    try {
      const response = await fetch(url, {signal: request.signal, headers: {Accept: 'application/json'}});
      if (!response.ok) throw new Error('Không tải được chỉ số của kỳ trước.');
      const reading = await response.json();
      if (pending !== request || request.signal.aborted) return;
      mode.value = String(reading.advanceBilling);
      start.value = reading.electricityStart ?? '';
      if (reading.alreadyBilledWaterEnd != null) {
        form.elements.electricityEnd.value = start.value;
        form.elements.waterStart.value = reading.alreadyBilledWaterEnd;
        form.elements.waterEnd.value = reading.alreadyBilledWaterEnd;
        meterFields.forEach(input => { input.readOnly = true; });
        status.textContent = 'Điện và nước theo đồng hồ kỳ trước đã tính trong bảng kê cũ. Kỳ này không tính lại.';
        return;
      }
      status.textContent = reading.electricityStart == null
        ? 'Chưa có chỉ số điện kỳ trước. Hãy nhập chỉ số đầu kỳ.'
        : 'Đã điền điện cuối kỳ trước. Bạn có thể sửa nếu công tơ đã thay.';
    } catch (error) {
      if (!request.signal.aborted) status.textContent = 'Không tải được chỉ số điện. Bạn có thể nhập thủ công.';
    }
  }

  period.addEventListener('change', () => {
    resetMeterFields();
    start.value = '';
    suggestReading(form.hasAttribute('data-inherit-mode') && !manualMode);
  });
  mode.addEventListener('change', () => {
    manualMode = true;
    resetMeterFields();
    start.value = '';
    suggestReading(false);
  });
  start.addEventListener('input', () => {
    pending?.abort();
    status.textContent = '';
  });
  if (!room) return;

  const searchBox = form.querySelector('[data-billing-search]');
  const roomSearch = searchBox.querySelector('input');
  const searchStatus = form.querySelector('[data-billing-search-status]');
  const roomMenu = form.querySelector('[data-billing-room-menu]');
  const roomRows = new Map([...roomMenu.querySelectorAll('[data-billing-room]')]
    .map(row => [row.dataset.billingRoom, row]));
  const fields = form.querySelector('[data-billing-fields]');
  const details = form.querySelector('[data-billing-room-details]');
  const waterPerson = form.elements.waterPersonCount;
  const personField = form.querySelector('[data-billing-water-person]');
  const [placeholder, ...options] = room.options;
  const numberFormat = new Intl.NumberFormat('vi-VN');
  const searchable = text => text.toLocaleLowerCase('vi').normalize('NFD')
    .replace(/\p{M}/gu, '').replaceAll('đ', 'd');
  const choices = options.map(option => ({
    option,
    label: searchable(option.textContent)
  }));

  function filterRooms() {
    const query = searchable(roomSearch.value.trim());
    const selected = room.value;
    const visible = choices.filter(({option, label}) => {
      const matches = label.includes(query);
      roomRows.get(option.value).hidden = !matches;
      return matches || option.value === selected;
    });
    room.replaceChildren(placeholder, ...visible.map(({option}) => option));
    room.value = selected;
    searchStatus.hidden = visible.some(({label}) => label.includes(query));
    searchStatus.textContent = searchStatus.hidden ? '' : 'Không tìm thấy phòng phù hợp.';
  }

  function changeRoom() {
    const option = room.selectedOptions[0];
    const hasRoom = Boolean(option?.value);
    fields.hidden = !hasRoom;
    fields.disabled = !hasRoom;
    details.hidden = !hasRoom;
    details.textContent = hasRoom
      ? [option.dataset.address, `Tiền phòng đã chốt: ${numberFormat.format(option.dataset.rent)} ₫/tháng`]
        .filter(Boolean).join(' · ')
      : '';
    const chargeByPerson = option?.dataset.waterMethod === 'PER_PERSON';
    personField.hidden = !chargeByPerson;
    waterPerson.disabled = !chargeByPerson;
    waterPerson.value = waterPerson.defaultValue;
    resetMeterFields();
    meterFields.forEach(input => { input.value = ''; });
    form.elements.requestedDueDate.value = '';
    mode.value = 'false';
    manualMode = false;
    filterRooms();
    suggestReading(true);
  }

  searchBox.hidden = false;
  roomMenu.hidden = false;
  roomMenu.addEventListener('click', event => {
    const row = event.target.closest('button')?.closest('[data-billing-room]');
    if (!row) return;
    if (room.value !== row.dataset.billingRoom) {
      room.value = row.dataset.billingRoom;
      changeRoom();
    }
    roomMenu.open = false;
    period.focus();
  });
  roomSearch.addEventListener('input', filterRooms);
  roomSearch.addEventListener('keydown', event => {
    if (event.key === 'Enter') event.preventDefault();
  });
  room.addEventListener('change', changeRoom);
  changeRoom();
});

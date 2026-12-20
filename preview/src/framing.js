// The chosen image stays in a temporary blob. Store a focal point in the
// original picture's coordinate space so the same crop survives a rotation.
function createFraming(dialog) {
  'use strict';
  const $ = id => document.getElementById(id);
  const view = $('frame-view');
  const zoom = $('frame-zoom');
  const pane = $('frame-panel');
  const area = view.parentElement;
  const initial = () => ({x:.5,y:.5,scale:100});
  const clamp = (n,min,max) => Math.max(min,Math.min(n,max));
  let editing = null;
  let original;
  let pointer = null;
  let panelScroll = 0;
  function geometry(node,photo) {
    const w = node.clientWidth, h = node.clientHeight;
    const byWidth = w >= h * photo.ratio;
    const rw = Math.max(w,h*photo.ratio) * photo.frame.scale/100;
    return {w,h,rw,rh:rw/photo.ratio,byWidth};
  }
  function place(node,photo) {
    const {w,h,rw,rh,byWidth} = geometry(node,photo);
    if (!w || !h) return;
    const {scale,x,y} = photo.frame;
    const offset = (point,viewport,size) => size-viewport < .01 ? 50 :
      clamp((point*size-viewport/2)/(size-viewport),0,1)*100;
    node.style.backgroundSize = byWidth ? scale+'% auto' : 'auto '+scale+'%';
    node.style.backgroundPosition = offset(x,w,rw)+'% '+offset(y,h,rh)+'%';
  }
  function draw(photo) {
    if (!photo.ratio) return;
    place(photo.target,photo);
    place(photo.sample,photo);
    if (photo === editing) {
      place(view,photo);
      $('frame-size').value = photo.frame.scale+'%';
      zoom.value = photo.frame.scale;
    }
  }
  function resizeView() {
    if (!editing) return;
    const {target,kind} = editing;
    const ratio = kind==='avatar' ? 1 : target.clientWidth / Math.max(1,target.clientHeight);
    const width = Math.min(area.clientWidth-12,ratio*(area.clientHeight-12));
    if (width <= 0) return;
    view.style.width = width+'px';
    view.style.height = width/ratio+'px';
    draw(editing);
  }
  function open(photo) {
    if (!photo.ratio) return;
    editing = photo;
    original = {...photo.frame};
    panelScroll = $('panel-body').scrollTop;
    dialog.dataset.framing = photo.kind;
    dialog.setAttribute('aria-labelledby','frame-heading');
    $('frame-heading').textContent = photo.kind==='avatar' ? '调整头像取景' : '调整壁纸取景';
    pane.hidden = false;
    view.style.backgroundImage = photo.target.style.backgroundImage;
    resizeView();
    pane.querySelector('.frame-content').scrollTop = 0;
    view.focus({preventScroll:true});
  }
  function close(apply) {
    if (!editing) return false;
    const photo = editing;
    if (!apply) photo.frame = original;
    editing = null;
    pointer = null;
    pane.hidden = true;
    view.removeAttribute('style');
    delete dialog.dataset.framing;
    dialog.setAttribute('aria-labelledby','appearance-name');
    $('panel-body').scrollTop = panelScroll;
    draw(photo);
    if (dialog.open) photo.sample.focus({preventScroll:true});
    return true;
  }
  const cancel = () => close(false);
  function register(target,sample,kind) {
    const photo = {target,sample,kind,ratio:0,frame:initial()};
    sample.addEventListener('click',()=>open(photo));
    const resize = new ResizeObserver(()=>{
      if (editing===photo) resizeView();
      else draw(photo);
    });
    resize.observe(target);
    resize.observe(sample);
    return image=>{
      if (editing===photo) cancel();
      photo.frame = initial();
      photo.ratio = image ? image.naturalWidth/image.naturalHeight : 0;
      sample.disabled = !image;
      if (image) draw(photo);
      else for (const node of [target,sample]) {
        node.style.backgroundSize = '';
        node.style.backgroundPosition = '';
      }
    };
  }
  function move(dx,dy) {
    if (!editing) return;
    const {w,h,rw,rh} = geometry(view,editing);
    if (!w || !h) return;
    const limit = (pos,viewport,size) => clamp(pos,viewport/(2*size),1-viewport/(2*size));
    const state = editing.frame;
    // When reducing zoom, clamp to the newly reachable area before panning.
    state.x = limit(limit(state.x,w,rw)-dx/rw,w,rw);
    state.y = limit(limit(state.y,h,rh)-dy/rh,h,rh);
    draw(editing);
  }
  view.addEventListener('pointerdown',e=>{
    if (!e.isPrimary || e.button!==0) return;
    view.setPointerCapture(e.pointerId);
    pointer = {id:e.pointerId,x:e.clientX,y:e.clientY};
  });
  view.addEventListener('pointermove',e=>{
    if (pointer?.id!==e.pointerId) return;
    move(e.clientX-pointer.x,e.clientY-pointer.y);
    pointer.x = e.clientX;
    pointer.y = e.clientY;
  });
  // A quick drag must not start an inertial scroll which eats the next tap.
  // Keep this limited to one finger inside the picture.
  view.addEventListener('touchmove',e=>{
    if (pointer && e.touches.length===1 && e.cancelable) e.preventDefault();
  },{passive:false});
  view.addEventListener('lostpointercapture',()=>{pointer=null;});
  view.addEventListener('keydown',e=>{
    const step = e.shiftKey ? 16 : 4;
    const delta = {ArrowRight:[step,0],ArrowLeft:[-step,0],ArrowUp:[0,-step],ArrowDown:[0,step]};
    if (Object.hasOwn(delta,e.key)) {
      e.preventDefault();
      move(...delta[e.key]);
    }
  });
  zoom.addEventListener('input',()=>{
    if (!editing) return;
    editing.frame.scale = zoom.valueAsNumber;
    move(0,0);
  });
  $('frame-reset').addEventListener('click',()=>{editing.frame=initial();draw(editing);});
  $('frame-apply').addEventListener('click',()=>close(true));
  $('frame-cancel').addEventListener('click',cancel);
  dialog.addEventListener('cancel',e=>{if (cancel()) e.preventDefault();});
  new ResizeObserver(resizeView).observe(area);
  return {register,cancel};
}

// Only inspect a small downsample of the image already displayed on this page.
// Use the two hues, not the raw pixel brightness, for a legible light/dark pair.
function sampleHues(image) {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 32;
  const ctx = canvas.getContext('2d');
  ctx.drawImage(image,0,0,32,32);
  const pixels = ctx.getImageData(0,0,32,32).data;
  const weights = Array(24).fill(0);
  for (let i = 0; i < pixels.length; i += 4) {
    const r = pixels[i], g = pixels[i+1], b = pixels[i+2];
    const max = Math.max(r,g,b), delta = max - Math.min(r,g,b);
    if (delta < 20 || pixels[i+3] < 128) continue;
    const sector = max === r ? (g-b)/delta : max === g ? 2+(b-r)/delta : 4+(r-g)/delta;
    const bucket = (24 + Math.round(sector*4)) % 24;
    weights[bucket] += delta;
  }
  const ranked = weights.map((weight,i) => ({hue:i*15,
    score:weight + (weights[(i+23)%24] + weights[(i+1)%24])*.4}))
    .sort((a,b)=>b.score-a.score);
  const main = ranked[0];
  if (main.score < 800) return null;
  const accent = ranked.find(item=>{
    const distance = Math.abs(item.hue-main.hue);
    return distance >= 75 && distance <= 285 && item.score >= main.score * .08;
  });
  return {primary:main.hue, secondary:accent?.hue ?? (main.hue + 150) % 360, paired:Boolean(accent)};
}

function createWallpaperPalette(wallpaper, note) {
  const root = document.documentElement;
  let source = null;
  return async function updatePalette() {
    const enabled = root.dataset.palette === 'wallpaper';
    note.hidden = !enabled;
    // Do not decode on every slider movement. Discard stale results when a
    // new image, preset or built-in day/night scene wins a race.
    const next = enabled ? wallpaper.style.backgroundImage || root.dataset.theme : null;
    if (next === source) return;
    source = next;
    delete root.dataset.sampled;
    root.style.removeProperty('--primary-hue');
    root.style.removeProperty('--secondary-hue');
    if (!enabled) return;
    note.textContent = '正在从壁纸取色…';
    try {
      const url = getComputedStyle(wallpaper).backgroundImage.match(/^url\(["']?((?:data:image\/webp;base64,|blob:)[^"')]+)["']?\)$/)?.[1];
      if (!url) throw Error();
      const img = new Image();
      img.src = url;
      await img.decode();
      if (next !== source) return;
      const colors = sampleHues(img);
      if (!colors) {
        note.textContent = '壁纸接近黑白，暂用海岸配色。';
        return;
      }
      root.style.setProperty('--primary-hue',colors.primary+'deg');
      root.style.setProperty('--secondary-hue',colors.secondary+'deg');
      root.dataset.sampled = '';
      note.textContent = colors.paired ? '已从壁纸取色，换图后自动更新。' : '已从壁纸取主色，并搭配对比色。';
    } catch {
      if (next === source) note.textContent = '无法从这张壁纸取色，暂用海岸配色。';
    }
  };
}

// 用户导入的 Live2D 模型存储（电脑版）：userData/models/<id>/ + registry.json
// 只存本地，不上传。导入校验与安卓版 ModelStore 一致。
const fs = require('fs');
const path = require('path');
const AdmZip = require('adm-zip');

function baseDir(userData) {
  const d = path.join(userData, 'models');
  fs.mkdirSync(d, { recursive: true });
  return d;
}
function registryPath(userData) { return path.join(baseDir(userData), 'registry.json'); }
function readRegistry(userData) {
  try { return JSON.parse(fs.readFileSync(registryPath(userData), 'utf8')); }
  catch (e) { return []; }
}
function writeRegistry(userData, arr) {
  fs.writeFileSync(registryPath(userData), JSON.stringify(arr, null, 2));
}

function listJson(userData) {
  const out = [];
  for (const item of readRegistry(userData)) {
    const entryFile = path.join(baseDir(userData), item.id, item.entry);
    if (!fs.existsSync(entryFile)) continue;
    out.push({
      id: 'user:' + item.id,
      name: item.name,
      url: 'aipet://user/' + item.id + '/' + item.entry.split(path.sep).join('/'),
      builtin: false
    });
  }
  return JSON.stringify(out);
}

function deleteModel(userData, jsId) {
  const id = jsId && jsId.startsWith('user:') ? jsId.slice(5) : jsId;
  if (!id || id.includes('/') || id.includes('\\') || id.includes('..')) return false;
  writeRegistry(userData, readRegistry(userData).filter(i => i.id !== id));
  fs.rmSync(path.join(baseDir(userData), id), { recursive: true, force: true });
  return true;
}

function findEntry(files) {
  let best = null;
  for (const f of files) {
    if (!f.toLowerCase().endsWith('.model3.json')) continue;
    const depth = f.split('/').length;
    if (!best || depth < best.split('/').length ||
        (depth === best.split('/').length && best.includes('-half') && !f.includes('-half'))) {
      best = f;
    }
  }
  return best;
}

function validate(root, entry, fileSet) {
  const missing = [];
  const json = JSON.parse(fs.readFileSync(path.join(root, entry), 'utf8'));
  const fr = json.FileReferences;
  if (!fr) return ['FileReferences'];
  const dir = entry.includes('/') ? entry.slice(0, entry.lastIndexOf('/') + 1) : '';
  const refs = [];
  const add = r => { if (r) refs.push(r); };
  add(fr.Moc); add(fr.Physics); add(fr.DisplayInfo);
  (fr.Textures || []).forEach(add);
  (fr.Expressions || []).forEach(e => add(e && e.File));
  Object.values(fr.Motions || {}).forEach(group =>
    (group || []).forEach(m => add(m && m.File)));
  if (!fr.Moc) missing.push('moc3 引用');
  for (const ref of refs) {
    const normalized = path.posix.normalize(dir + ref.replace(/\\/g, '/'));
    if (normalized.startsWith('..') || !fileSet.has(normalized)) missing.push(ref);
  }
  return missing;
}

/** 导入 zip，返回 JSON 字符串 {ok,id,name} 或 {error} */
function importZip(userData, zipPath) {
  const tmp = path.join(userData, 'import_tmp_' + Date.now());
  try {
    fs.mkdirSync(tmp, { recursive: true });
    const zip = new AdmZip(zipPath);
    const entries = zip.getEntries();
    if (entries.length > 3000) throw new Error('zip 内文件太多');
    const fileSet = new Set();
    let total = 0;
    for (const e of entries) {
      const name = e.entryName.replace(/\\/g, '/');
      if (name.startsWith('__MACOSX/') || name.endsWith('/.DS_Store')) continue;
      const dest = path.join(tmp, name);
      if (!path.resolve(dest).startsWith(path.resolve(tmp))) {
        throw new Error('zip 内含非法路径：' + name);
      }
      if (e.isDirectory) { fs.mkdirSync(dest, { recursive: true }); continue; }
      total += e.header.size;
      if (total > 300 * 1024 * 1024) throw new Error('模型包太大（超过 300MB）');
      fs.mkdirSync(path.dirname(dest), { recursive: true });
      fs.writeFileSync(dest, e.getData());
      fileSet.add(name);
    }
    if (!fileSet.size) throw new Error('zip 是空的或不是有效的 zip 文件');
    const entry = findEntry([...fileSet]);
    if (!entry) throw new Error('包里没有找到 .model3.json，这不是完整的 Live2D 模型包');
    const missing = validate(tmp, entry, fileSet);
    if (missing.length) {
      throw new Error('模型缺文件：' + missing.join('、') + '，请确认 zip 是完整模型包');
    }
    let name = path.basename(zipPath).replace(/\.zip$/i, '');
    if (!name) name = path.basename(entry).replace('.model3.json', '');
    const slug = name.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '') || 'model';
    const id = slug + '_' + Date.now();
    fs.renameSync(tmp, path.join(baseDir(userData), id));
    const reg = readRegistry(userData);
    reg.push({ id, name, entry });
    writeRegistry(userData, reg);
    return JSON.stringify({ ok: true, id: 'user:' + id, name });
  } catch (e) {
    fs.rmSync(tmp, { recursive: true, force: true });
    return JSON.stringify({ error: e.message || String(e) });
  }
}

module.exports = { listJson, deleteModel, importZip, baseDir };

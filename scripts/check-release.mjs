import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

// Inspect exactly the staged tree, not working files, ignored credentials or git history.
const cwd=fileURLToPath(new URL('../',import.meta.url));
const git=(...args)=>execFileSync('git',args,{cwd,maxBuffer:8*1024*1024});
const index=git('ls-files','--stage','-z').toString().split('\0').filter(Boolean);
if(!index.length)throw Error('No staged or tracked files');
const checks=[
  ['private network address',/\b(?!pc\.demo\.ts\.net\b)[a-z0-9-]+\.[a-z0-9-]+\.ts\.net\b/i],
  ['user home path',/(?:[A-Z]:[\\/]+Users[\\/]+|\/(?:home|Users)\/)[\w.-]+/i],
  ['private key',/-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----/],
  ['credential-like content',/\b(?:sk-(?:proj-)?|gh[pousr]_|github_pat_)[\w-]{24,}|[?&]token=[\w-]{32,}/],
];
function reject(file,why){console.error(`${JSON.stringify(file)}: ${why}`);process.exitCode=1;}
for(const item of index){
  const [mode,oid,stage]=item.slice(0,item.indexOf('\t')).split(' ');
  const file=item.slice(item.indexOf('\t')+1);
  if(!/^100(644|755)$/.test(mode)||stage!=='0'||/(^|\/)(\.local|\.env[^/]*|node_modules|data|build|temp|config\.json|codex\.config\.json|.*-devices\.json|enrollment-token)(\/|$)/i.test(file)||
     !/(?:\.(?:js|mjs|json|java|md|ps1|xml|txt|svg|yml)|(?:^|\/)(?:LICENSE|\.gitignore|\.gitattributes))$/i.test(file)){
    reject(file,'unexpected file or mode');continue;
  }
  const buf=git('cat-file','blob',oid);
  if(buf.includes(0)||buf.length>1024*1024){reject(file,'binary or oversized file');continue;}
  const text=buf.toString('utf8');
  for(const [why,pattern] of checks)if(pattern.test(text))reject(file,why);
}
if(!process.exitCode)console.log(`PASS: ${index.length} indexed source files checked. Review the diff before publishing.`);

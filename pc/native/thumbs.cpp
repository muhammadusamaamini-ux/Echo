// Echo's previews in File Explorer, for files Windows can't preview by itself:
// iPhone photos (.heic/.heif) and videos such as iPhone .MOV (HEVC), .mkv and .avi.
// Videos: Echo's own FFmpeg takes a frame. HEIC photos: Echo (as Node) decodes them with libheif.
// Files that are only in OneDrive (not on this PC) are left alone, so nothing is downloaded just for a preview.
#include <windows.h>
#include <shlobj.h>
#include <shlwapi.h>
#include <thumbcache.h>
#include <propsys.h>
#include <new>
#include <string>
#include <vector>

// {6B3A1C52-8E1F-4C7A-9D2E-5E40EC0A7A11}
static const CLSID CLSID_EchoThumbs = { 0x6b3a1c52, 0x8e1f, 0x4c7a, { 0x9d, 0x2e, 0x5e, 0x40, 0xec, 0x0a, 0x7a, 0x11 } };

static HMODULE g_mod = nullptr;
static long g_refs = 0;
static HANDLE g_slots = nullptr; // at most 3 previews made at the same time

static std::wstring dirOf(const std::wstring& p) { size_t i = p.find_last_of(L"\\/"); return i == std::wstring::npos ? L"" : p.substr(0, i); }
static std::wstring readText(const std::wstring& file) {
  HANDLE h = CreateFileW(file.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, 0, nullptr);
  if (h == INVALID_HANDLE_VALUE) return L"";
  char buf[2048]; DWORD n = 0; ReadFile(h, buf, sizeof(buf) - 1, &n, nullptr); CloseHandle(h);
  buf[n] = 0;
  std::string s(buf);
  while (!s.empty() && (s.back() == '\n' || s.back() == '\r' || s.back() == ' ')) s.pop_back();
  int len = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, nullptr, 0);
  std::wstring w(len ? len - 1 : 0, L'\0');
  if (len > 1) MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, &w[0], len);
  return w;
}
// Echo writes where it is installed into echo-home.txt next to this DLL.
static std::wstring echoResources() {
  wchar_t me[MAX_PATH]; GetModuleFileNameW(g_mod, me, MAX_PATH);
  return readText(dirOf(me) + L"\\echo-home.txt");
}

static bool run(const std::wstring& exe, std::wstring cmd, bool asNode, DWORD waitMs) {
  std::vector<wchar_t> env;
  if (asNode) { // the same environment plus ELECTRON_RUN_AS_NODE=1 (Echo.exe then works as plain Node)
    wchar_t* e = GetEnvironmentStringsW();
    for (wchar_t* p = e; *p; p += wcslen(p) + 1) env.insert(env.end(), p, p + wcslen(p) + 1);
    FreeEnvironmentStringsW(e);
    const wchar_t* add = L"ELECTRON_RUN_AS_NODE=1";
    env.insert(env.end(), add, add + wcslen(add) + 1);
    env.push_back(0);
  }
  STARTUPINFOW si = { sizeof(si) }; si.dwFlags = STARTF_USESHOWWINDOW; si.wShowWindow = SW_HIDE;
  PROCESS_INFORMATION pi = {};
  if (!CreateProcessW(exe.c_str(), &cmd[0], nullptr, nullptr, FALSE, CREATE_NO_WINDOW | CREATE_UNICODE_ENVIRONMENT | BELOW_NORMAL_PRIORITY_CLASS,
                      asNode ? env.data() : nullptr, nullptr, &si, &pi)) return false;
  DWORD r = WaitForSingleObject(pi.hProcess, waitMs);
  if (r != WAIT_OBJECT_0) TerminateProcess(pi.hProcess, 1);
  DWORD code = 1; GetExitCodeProcess(pi.hProcess, &code);
  CloseHandle(pi.hThread); CloseHandle(pi.hProcess);
  return r == WAIT_OBJECT_0 && code == 0;
}

class Thumb : public IInitializeWithItem, public IThumbnailProvider {
  long refs = 1;
  std::wstring path;
public:
  Thumb() { InterlockedIncrement(&g_refs); }
  ~Thumb() { InterlockedDecrement(&g_refs); }
  IFACEMETHODIMP QueryInterface(REFIID riid, void** ppv) {
    static const QITAB qit[] = { QITABENT(Thumb, IInitializeWithItem), QITABENT(Thumb, IThumbnailProvider), { 0 } };
    return QISearch(this, qit, riid, ppv);
  }
  IFACEMETHODIMP_(ULONG) AddRef() { return InterlockedIncrement(&refs); }
  IFACEMETHODIMP_(ULONG) Release() { long r = InterlockedDecrement(&refs); if (!r) delete this; return r; }
  IFACEMETHODIMP Initialize(IShellItem* item, DWORD) {
    PWSTR p = nullptr;
    HRESULT hr = item->GetDisplayName(SIGDN_FILESYSPATH, &p);
    if (FAILED(hr)) return hr;
    path = p; CoTaskMemFree(p);
    return S_OK;
  }
  IFACEMETHODIMP GetThumbnail(UINT cx, HBITMAP* phbmp, WTS_ALPHATYPE* alpha) {
    *phbmp = nullptr;
    DWORD attr = GetFileAttributesW(path.c_str());
    if (attr == INVALID_FILE_ATTRIBUTES) return E_FAIL;
    const wchar_t* ext = PathFindExtensionW(path.c_str());
    bool photo = !_wcsicmp(ext, L".heic") || !_wcsicmp(ext, L".heif");
    // only in OneDrive: a photo is small, so it's fine to fetch; a video isn't fetched just for a preview
    if (!photo && (attr & (FILE_ATTRIBUTE_RECALL_ON_DATA_ACCESS | FILE_ATTRIBUTE_RECALL_ON_OPEN | FILE_ATTRIBUTE_OFFLINE))) return E_FAIL;
    std::wstring res = echoResources();
    if (res.empty()) return E_FAIL;
    wchar_t tmp[MAX_PATH]; GetTempPathW(MAX_PATH, tmp);
    wchar_t out[MAX_PATH]; GetTempFileNameW(tmp, L"eth", 0, out);
    std::wstring bmp = std::wstring(out) + L".bmp";
    DeleteFileW(out);
    if (cx < 32) cx = 32; if (cx > 1024) cx = 1024;
    wchar_t size[16]; wsprintfW(size, L"%u", cx);
    if (!g_slots) return E_FAIL;
    WaitForSingleObject(g_slots, 60000);
    bool ok;
    if (photo) {
      std::wstring exe = dirOf(res) + L"\\Echo.exe";
      std::wstring js = res + L"\\app.asar.unpacked\\src\\thumbcli.js";
      ok = run(exe, L"\"" + exe + L"\" \"" + js + L"\" \"" + path + L"\" \"" + bmp + L"\" " + size, true, 45000);
    } else {
      std::wstring ff = res + L"\\app.asar.unpacked\\node_modules\\ffmpeg-static\\ffmpeg.exe";
      std::wstring vf = std::wstring(L"scale=") + size + L":" + size + L":force_original_aspect_ratio=decrease";
      std::wstring tail = L" -frames:v 1 -an -vf " + vf + L" -pix_fmt bgr24 -y \"" + bmp + L"\"";
      ok = run(ff, L"\"" + ff + L"\" -hide_banner -loglevel error -ss 2 -i \"" + path + L"\"" + tail, false, 30000);
      if (!ok || GetFileAttributesW(bmp.c_str()) == INVALID_FILE_ATTRIBUTES) // a very short video: its first frame
        ok = run(ff, L"\"" + ff + L"\" -hide_banner -loglevel error -i \"" + path + L"\"" + tail, false, 30000);
    }
    ReleaseSemaphore(g_slots, 1, nullptr);
    if (!ok) { DeleteFileW(bmp.c_str()); return E_FAIL; }
    HBITMAP h = (HBITMAP)LoadImageW(nullptr, bmp.c_str(), IMAGE_BITMAP, 0, 0, LR_LOADFROMFILE | LR_CREATEDIBSECTION);
    DeleteFileW(bmp.c_str());
    if (!h) return E_FAIL;
    *phbmp = h;
    *alpha = WTSAT_RGB;
    return S_OK;
  }
};

class Factory : public IClassFactory {
public:
  IFACEMETHODIMP QueryInterface(REFIID riid, void** ppv) {
    static const QITAB qit[] = { QITABENT(Factory, IClassFactory), { 0 } };
    return QISearch(this, qit, riid, ppv);
  }
  IFACEMETHODIMP_(ULONG) AddRef() { return 2; }
  IFACEMETHODIMP_(ULONG) Release() { return 1; }
  IFACEMETHODIMP CreateInstance(IUnknown* outer, REFIID riid, void** ppv) {
    *ppv = nullptr;
    if (outer) return CLASS_E_NOAGGREGATION;
    Thumb* t = new (std::nothrow) Thumb();
    if (!t) return E_OUTOFMEMORY;
    HRESULT hr = t->QueryInterface(riid, ppv);
    t->Release();
    return hr;
  }
  IFACEMETHODIMP LockServer(BOOL lock) { if (lock) InterlockedIncrement(&g_refs); else InterlockedDecrement(&g_refs); return S_OK; }
};
static Factory g_factory;

STDAPI DllGetClassObject(REFCLSID clsid, REFIID riid, void** ppv) {
  if (!IsEqualCLSID(clsid, CLSID_EchoThumbs)) { *ppv = nullptr; return CLASS_E_CLASSNOTAVAILABLE; }
  return g_factory.QueryInterface(riid, ppv);
}
STDAPI DllCanUnloadNow() { return g_refs == 0 ? S_OK : S_FALSE; }

BOOL APIENTRY DllMain(HMODULE mod, DWORD reason, LPVOID) {
  if (reason == DLL_PROCESS_ATTACH) { g_mod = mod; DisableThreadLibraryCalls(mod); g_slots = CreateSemaphoreW(nullptr, 3, 3, nullptr); }
  return TRUE;
}

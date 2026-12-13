using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Text.RegularExpressions;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

internal sealed class NetEaseWebLogin : Form
{
    private const string LoginUrl = "https://music.163.com/";
    private const string AccountUrl = "https://music.163.com/api/w/nuser/account/get";
    private static readonly Regex CookieValue = new Regex(@"\A[\x21\x23-\x2B\x2D-\x3A\x3C-\x5B\x5D-\x7E]{1,12000}\z");
    private readonly WebView2 browser = new WebView2 { Dock = DockStyle.Fill };
    private readonly TextBox location = new TextBox { Dock = DockStyle.Top, ReadOnly = true, Text = LoginUrl };
    private readonly Label status = new Label { AutoSize = true, Padding = new Padding(8, 10, 0, 0) };
    private readonly Button sync = new Button { Text = "同步到客户端", Width = 130, Height = 32, Enabled = false };
    private int result;

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length != 1) return 2;
        try
        {
            CoreWebView2Environment.GetAvailableBrowserVersionString();
            if (args[0] == "--check-runtime") return 0;
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            using (var window = new NetEaseWebLogin(args[0]))
            {
                Application.Run(window);
                return window.result;
            }
        }
        catch (WebView2RuntimeNotFoundException) { return 3; }
        catch (Exception) { return 2; }
    }

    private NetEaseWebLogin(string profilePath)
    {
        Text = "网易云音乐官网登录";
        ClientSize = new Size(920, 690);
        MinimumSize = new Size(570, 460);
        StartPosition = FormStartPosition.CenterScreen;
        var footer = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 46, Padding = new Padding(8, 4, 8, 4) };
        status.Text = "请在网易云官网登录，完成后点击同步。";
        footer.Controls.Add(sync);
        footer.Controls.Add(status);
        Controls.Add(browser);
        Controls.Add(location);
        Controls.Add(footer);

        Shown += async delegate
        {
            try
            {
                var environment = await CoreWebView2Environment.CreateAsync(null, profilePath);
                if (IsDisposed) return;
                if (!string.Equals(Path.GetFullPath(profilePath), Path.GetFullPath(environment.UserDataFolder),
                    StringComparison.OrdinalIgnoreCase))
                {
                    result = 2;
                    Close();
                    return;
                }
                await browser.EnsureCoreWebView2Async(environment);
                if (IsDisposed) return;
                ConfigureBrowser(browser.CoreWebView2, environment, location);
                browser.CoreWebView2.Navigate(LoginUrl);
                sync.Enabled = true;
            }
            catch (WebView2RuntimeNotFoundException) { result = 3; Close(); }
            catch (Exception) { result = 2; Close(); }
        };
        sync.Click += async delegate
        {
            sync.Enabled = false;
            try
            {
                var selected = new Dictionary<string, string>(StringComparer.Ordinal);
                foreach (var cookie in await browser.CoreWebView2.CookieManager.GetCookiesAsync(AccountUrl))
                {
                    if ((cookie.Name == "MUSIC_U" || cookie.Name == "__csrf" || cookie.Name == "NMTID")
                        && CookieValue.IsMatch(cookie.Value) && !selected.ContainsKey(cookie.Name))
                        selected.Add(cookie.Name, cookie.Value);
                }
                if (IsDisposed) return;
                if (!selected.ContainsKey("MUSIC_U"))
                {
                    status.Text = "尚未读到登录会话，请先在网页完成登录。";
                    return;
                }
                var pairs = new List<string>();
                foreach (var cookie in selected) pairs.Add(cookie.Key + "=" + cookie.Value);
                using (var output = new StreamWriter(Console.OpenStandardOutput()))
                    output.Write(string.Join("; ", pairs));
                Close();
            }
            catch (Exception)
            {
                if (!IsDisposed) status.Text = "暂时无法同步，请再次点击同步。";
            }
            finally
            {
                if (!IsDisposed) sync.Enabled = true;
            }
        };
    }

    private void ConfigureBrowser(CoreWebView2 web, CoreWebView2Environment environment, TextBox address)
    {
        web.Settings.AreDevToolsEnabled = false;
        web.Settings.IsWebMessageEnabled = false;
        web.Settings.AreHostObjectsAllowed = false;
        web.NavigationStarting += delegate(object sender, CoreWebView2NavigationStartingEventArgs e)
        {
            if (!IsLoginPage(e.Uri)) e.Cancel = true;
        };
        web.SourceChanged += delegate
        {
            Uri page;
            if (Uri.TryCreate(web.Source, UriKind.Absolute, out page))
                address.Text = page.GetLeftPart(UriPartial.Path);
        };
        web.DownloadStarting += delegate(object sender, CoreWebView2DownloadStartingEventArgs e) { e.Cancel = true; };
        web.NewWindowRequested += async delegate(object sender, CoreWebView2NewWindowRequestedEventArgs e)
        {
            using (var deferral = e.GetDeferral())
            {
                if (!e.IsUserInitiated || !IsLoginPage(e.Uri))
                {
                    e.Handled = true;
                    return;
                }
                var popup = new Form { Text = "网易云音乐账号授权", Size = new Size(660, 610) };
                var popupView = new WebView2 { Dock = DockStyle.Fill };
                var popupAddress = new TextBox { Dock = DockStyle.Top, ReadOnly = true };
                popup.Controls.Add(popupView);
                popup.Controls.Add(popupAddress);
                try
                {
                    await popupView.EnsureCoreWebView2Async(environment);
                    if (IsDisposed)
                    {
                        e.Handled = true;
                        popup.Dispose();
                        return;
                    }
                    ConfigureBrowser(popupView.CoreWebView2, environment, popupAddress);
                    popupView.CoreWebView2.WindowCloseRequested += delegate { popup.Close(); };
                    e.NewWindow = popupView.CoreWebView2;
                    popup.Show(this);
                }
                catch (Exception)
                {
                    e.Handled = true;
                    popup.Dispose();
                    if (!IsDisposed) status.Text = "无法打开授权网页，请重试。";
                }
            }
        };
    }

    private static bool IsLoginPage(string address)
    {
        Uri uri;
        if (!Uri.TryCreate(address, UriKind.Absolute, out uri) || uri.Scheme != Uri.UriSchemeHttps
            || uri.Port != 443 || uri.UserInfo.Length != 0) return false;
        string host = uri.IdnHost;
        return host == "music.163.com" || host.EndsWith(".music.163.com", StringComparison.Ordinal)
            || host == "reg.163.com" || host == "dl.reg.163.com" || host == "id.163.com"
            || host == "passport.163.com" || host == "qa-yyy.igame.163.com"
            || host == "open.weixin.qq.com" || host == "graph.qq.com" || host == "xui.ptlogin2.qq.com"
            || host == "ssl.ptlogin2.qq.com" || host == "api.weibo.com" || host == "passport.weibo.com";
    }
}

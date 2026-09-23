using System.Windows;
using System.Windows.Threading;
using ConnectEd.Palm.Data;
using ConnectEd.Palm.Palm;
using ConnectEd.Palm.ViewModels;
using ConnectEd.Palm.Views;
using Microsoft.Extensions.DependencyInjection;

namespace ConnectEd.Palm;

public partial class App : Application
{
    private readonly IServiceProvider _services;

    public App()
    {
        var sc = new ServiceCollection();
        sc.AddSingleton<PalmDatabase>();
        sc.AddSingleton<PalmService>();
        sc.AddSingleton<MainViewModel>();
        sc.AddSingleton<MainWindow>();
        _services = sc.BuildServiceProvider();
    }

    protected override async void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);

        DispatcherUnhandledException += OnDispatcherUnhandledException;

        var window = _services.GetRequiredService<MainWindow>();
        window.Show();

        await _services.GetRequiredService<MainViewModel>().InitialiseAsync();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        try { _services.GetRequiredService<MainViewModel>().Shutdown(); }
        catch { /* best effort */ }
        base.OnExit(e);
    }

    private void OnDispatcherUnhandledException(object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        MessageBox.Show(e.Exception.ToString(), "Unexpected error", MessageBoxButton.OK, MessageBoxImage.Error);
        e.Handled = true;
    }
}

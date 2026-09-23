using System.Windows;
using ConnectEd.Palm.ViewModels;
using Wpf.Ui.Appearance;
using Wpf.Ui.Controls;

namespace ConnectEd.Palm.Views;

public partial class MainWindow : FluentWindow
{
    private readonly MainViewModel _vm;

    public MainWindow(MainViewModel vm)
    {
        _vm = vm;
        DataContext = vm;
        InitializeComponent();

        SystemThemeWatcher.Watch(this);
    }

    private async void OnEnrollClick(object sender, RoutedEventArgs e)
    {
        var name = NameBox.Text?.Trim() ?? "";
        if (string.IsNullOrEmpty(name)) return;

        EnrollButton.IsEnabled = false;
        try
        {
            if (await _vm.EnrollAsync(name))
                NameBox.Text = "";
        }
        finally
        {
            EnrollButton.IsEnabled = true;
        }
    }
}

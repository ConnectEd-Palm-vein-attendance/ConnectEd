using System.Globalization;
using System.Windows;
using System.Windows.Data;
using System.Windows.Media;
using ConnectEd.Palm.ViewModels;

namespace ConnectEd.Palm.Converters;

/// <summary>ResultKind -> accent brush for the status banner.</summary>
public sealed class ResultKindToBrushConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) => value switch
    {
        ResultKind.Success => new SolidColorBrush(Color.FromRgb(0x1F, 0x7A, 0x33)),
        ResultKind.Failure => new SolidColorBrush(Color.FromRgb(0x9B, 0x22, 0x26)),
        ResultKind.Info => new SolidColorBrush(Color.FromRgb(0x2A, 0x3A, 0x5E)),
        _ => Brushes.Transparent,
    };

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

/// <summary>Empty/whitespace string -> Collapsed, otherwise Visible.</summary>
public sealed class StringToVisibilityConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) =>
        string.IsNullOrWhiteSpace(value as string) ? Visibility.Collapsed : Visibility.Visible;

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

/// <summary>bool -> Visibility, with "invert" as parameter.</summary>
public sealed class BoolToVisibilityConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        bool b = value is true;
        if (string.Equals(parameter as string, "invert", StringComparison.OrdinalIgnoreCase)) b = !b;
        return b ? Visibility.Visible : Visibility.Collapsed;
    }

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

public sealed class DistanceToTextConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
        => value is int mm && mm > 0 ? $"{mm} mm" : "— —";

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

/// <summary>fraction (0..1) * parameter (track length in px) -> px. Used for the meter geometry.</summary>
public sealed class FractionToLengthConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        double f = value is double d ? d : 0d;
        double len = parameter is string s && double.TryParse(s, NumberStyles.Any, CultureInfo.InvariantCulture, out var p) ? p : 0d;
        return Math.Clamp(f, 0d, 1d) * len;
    }

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

/// <summary>PalmPosition -> colour (green in zone, amber when adjusting, grey when absent).</summary>
public sealed class PalmPositionToBrushConverter : IValueConverter
{
    public static readonly SolidColorBrush Good = new(Color.FromRgb(0x2F, 0x9E, 0x44));
    public static readonly SolidColorBrush Adjust = new(Color.FromRgb(0xE8, 0xA3, 0x17));
    public static readonly SolidColorBrush Idle = new(Color.FromRgb(0x5A, 0x5A, 0x5A));

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var brush = value?.ToString() switch
        {
            "Good" => Good,
            "TooClose" or "TooFar" => Adjust,
            _ => Idle,
        };
        return brush;
    }

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

/// <summary>Visible when value.ToString() equals the ConverterParameter (comma-separated list allowed).</summary>
public sealed class EnumToVisibilityConverter : IValueConverter
{
    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture)
    {
        var current = value?.ToString() ?? "";
        var wanted = (parameter as string ?? "").Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        return wanted.Contains(current, StringComparer.OrdinalIgnoreCase) ? Visibility.Visible : Visibility.Collapsed;
    }

    public object ConvertBack(object? value, Type t, object? p, CultureInfo c) => Binding.DoNothing;
}

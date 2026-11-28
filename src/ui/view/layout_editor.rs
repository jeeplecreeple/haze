//! Settings > Layout: a little picture of the window you can rearrange, plus the sizes.

use iced::widget::{Column, Space, column, container, row, slider, text, toggler};
use iced::{Alignment, Fill, Length};

use super::super::icon;
use super::super::{App, Edit, Message, style};
use super::El;
use crate::config::{BAR_ITEMS, Edge, Layout, NAV_ITEMS, Side};

static COLUMNS: [(&str, &str); 4] = [("title", "Title"), ("artist", "Artist"), ("album", "Album"), ("duration", "Length")];

impl App {
    /// A message that swaps in the layout with one change made.
    fn with_layout(&self, change: impl Fn(&mut Layout) + 'static) -> Message {
        let mut l = self.config.layout.clone();
        l.show_side_panel = self.show_side_panel;
        change(&mut l);
        Message::Edit(Edit::LayoutStyle(Box::new(l)))
    }

    fn l_num<'a>(&self, label: &'a str, value: f32, range: std::ops::RangeInclusive<f32>, set: fn(&mut Layout, f32)) -> El<'a> {
        let base = self.config.layout.clone();
        let panel = self.show_side_panel;
        self.setting(
            label,
            row![
                slider(range, value, move |v| {
                    let mut l = base.clone();
                    l.show_side_panel = panel;
                    set(&mut l, v);
                    Message::Edit(Edit::LayoutStyle(Box::new(l)))
                })
                .step(1.0_f32)
                .height(16)
                .style(style::form_slider(self.colors))
                .width(Fill),
                text(format!("{value:.0}")).size(self.fs(0.9)).width(44),
            ]
            .spacing(10)
            .align_y(Alignment::Center),
        )
    }

    fn toggle_l<'a>(&'a self, label: &'a str, value: bool, set: fn(&mut Layout, bool)) -> El<'a> {
        self.setting(label, toggler(value).size(20).on_toggle(move |v| self.with_layout(move |l| set(l, v))))
    }

    /// A list you switch items on and off in, and reorder with the arrows: song columns, sidebar
    /// links, player bar buttons.
    fn ordered<'a>(&'a self, all: &'static [(&'static str, &'static str)], current: &[String], list: fn(&mut Layout) -> &mut Vec<String>) -> El<'a> {
        let mut rows = Column::new().spacing(8);
        for (i, (key, label)) in all.iter().enumerate() {
            let place = current.iter().position(|c| c == key);
            let up = place.filter(|&p| p > 0).map(|p| self.with_layout(move |l| list(l).swap(p, p - 1)));
            let down = place.filter(|&p| p + 1 < current.len()).map(|p| self.with_layout(move |l| list(l).swap(p, p + 1)));
            let toggle = toggler(place.is_some()).size(18).on_toggle(move |v| {
                self.with_layout(move |l| {
                    let items = list(l);
                    items.retain(|c| c != key);
                    if v {
                        // Back in its usual place among the ones still shown.
                        let at = all[..i].iter().filter(|(k, _)| items.iter().any(|c| c == k)).count();
                        items.insert(at.min(items.len()), key.to_string());
                    }
                })
            });
            let mut line = row![toggle, text(*label).size(self.fs(0.95)).width(110)].spacing(10).align_y(Alignment::Center);
            if let Some(p) = place {
                line = line
                    .push(self.icon_button(icon::CHEVRON_UP, self.fs(0.85), up, false))
                    .push(self.icon_button(icon::CHEVRON_DOWN, self.fs(0.85), down, false))
                    .push(self.muted(format!("#{}", p + 1)).size(self.fs(0.8)).wrapping(text::Wrapping::None));
            }
            rows = rows.push(line);
        }
        rows.into()
    }

    /// One panel in the picture: its name and buttons to move or hide it.
    fn layout_box<'a>(&self, title: &'a str, buttons: Vec<El<'a>>, width: Length, height: Length, strong: bool) -> El<'a> {
        let mut col = Column::new().spacing(6).align_x(Alignment::Center).push(
            text(title).size(self.fs(0.85)).font(self.weight(iced::font::Weight::Semibold)),
        );
        for b in buttons {
            col = col.push(b);
        }
        let fill = if strong { style::tint(self.colors, 0.14) } else { style::tint(self.colors, 0.07) };
        container(col).center_x(width).center_y(height).padding(6).style(style::tile(fill, self.r())).into()
    }

    pub(super) fn layout_editor(&self) -> El<'_> {
        let l = &self.config.layout;
        let panel = self.show_side_panel;
        let flip = |s: Side| if s == Side::Left { Side::Right } else { Side::Left };
        let (side_label, queue_label) = (
            if l.sidebar == Side::Left { "Move right" } else { "Move left" },
            if l.side_panel == Side::Left { "Move right" } else { "Move left" },
        );
        let h = Length::Fixed(200.0);
        let sidebar = l.show_sidebar.then(|| {
            let s = l.sidebar;
            self.layout_box(
                "Sidebar",
                vec![
                    self.small_button(None, side_label, self.with_layout(move |l| l.sidebar = flip(s))),
                    self.small_button(None, "Hide", self.with_layout(|l| l.show_sidebar = false)),
                ],
                Length::Fixed((l.sidebar_width * 0.45).clamp(90.0, 170.0)),
                h,
                false,
            )
        });
        let queue = panel.then(|| {
            let s = l.side_panel;
            self.layout_box(
                "Queue",
                vec![
                    self.small_button(None, queue_label, self.with_layout(move |l| l.side_panel = flip(s))),
                    self.small_button(None, "Hide", self.with_layout(|l| l.show_side_panel = false)),
                ],
                Length::Fixed((l.side_panel_width * 0.42).clamp(90.0, 210.0)),
                h,
                false,
            )
        });
        let main = self.layout_box("Your music", Vec::new(), Length::Fill, h, true);
        let mut left = Vec::new();
        let mut right = Vec::new();
        if let Some(s) = sidebar {
            if l.sidebar == Side::Left { left.push(s) } else { right.push(s) }
        }
        if let Some(q) = queue {
            if l.side_panel == Side::Left { left.push(q) } else { right.insert(0, q) }
        }
        let gap = (l.gap * 0.6).clamp(2.0, 20.0);
        let body = iced::widget::Row::with_children(left).push(main).extend(right).spacing(gap);
        let edge = l.player_bar;
        let bar = container(
            row![
                text("Player bar").size(self.fs(0.85)).font(self.weight(iced::font::Weight::Semibold)).width(Fill),
                self.small_button(
                    None,
                    if edge == Edge::Top { "Move to the bottom" } else { "Move to the top" },
                    self.with_layout(move |l| l.player_bar = if edge == Edge::Top { Edge::Bottom } else { Edge::Top }),
                ),
            ]
            .align_y(Alignment::Center),
        )
        .padding([6, 12])
        .width(Fill)
        .style(style::tile(style::tint(self.colors, 0.11), self.r()));
        let picture = match edge {
            Edge::Top => column![bar, body],
            Edge::Bottom => column![body, bar],
        }
        .spacing(gap);

        let mut hidden = row![].spacing(8);
        if !l.show_sidebar {
            hidden = hidden.push(self.small_button(Some(icon::LIBRARY), "Show the sidebar", self.with_layout(|l| l.show_sidebar = true)));
        }
        if !panel {
            hidden = hidden.push(self.small_button(Some(icon::LIST_MUSIC), "Show the queue", self.with_layout(|l| l.show_side_panel = true)));
        }

        let rows = vec![
            text("Click the buttons in the picture to move or hide panels. The window changes as you go.")
                .size(self.fs(0.9))
                .color(self.colors.muted_text)
                .into(),
            container(picture).padding(12).width(Fill).style(style::tile(style::tint(self.colors, 0.03), self.panel_r())).into(),
            hidden.into(),
            self.toggle_l("Icons-only sidebar", l.sidebar_icons_only, |l, v| l.sidebar_icons_only = v),
            self.l_num("Sidebar width", l.sidebar_width, 160.0..=360.0, |l, v| l.sidebar_width = v),
            self.l_num("Queue width", l.side_panel_width, 220.0..=520.0, |l, v| l.side_panel_width = v),
            self.l_num("Space between panels", l.gap, 0.0..=32.0, |l, v| l.gap = v),
            self.l_num("Space inside the page", l.padding, 0.0..=56.0, |l, v| l.padding = v),
            self.setting("Song list columns", self.ordered(&COLUMNS, &l.track_columns, |l| &mut l.track_columns)),
            self.toggle_l("Song numbers", l.track_numbers, |l, v| l.track_numbers = v),
            self.toggle_l("Stripe every other song", l.row_stripes, |l, v| l.row_stripes = v),
            self.l_num("Playlist picture size", l.playlist_thumb_size, 20.0..=72.0, |l, v| l.playlist_thumb_size = v),
            self.toggle_l("Owner under playlist names", l.playlist_subtitles, |l, v| l.playlist_subtitles = v),
            self.setting("Sidebar links", self.ordered(&NAV_ITEMS, &l.nav_items, |l| &mut l.nav_items)),
            self.setting("Player bar buttons", self.ordered(&BAR_ITEMS, &l.bar_items, |l| &mut l.bar_items)),
            self.toggle_l("Shuffle and repeat in the player bar", l.bar_shuffle_repeat, |l, v| l.bar_shuffle_repeat = v),
            self.toggle_l("Seek bar in the player bar", l.bar_seek, |l, v| l.bar_seek = v),
            self.l_num("Player bar cover size", l.bar_cover_size, 24.0..=120.0, |l, v| l.bar_cover_size = v),
            Space::new().height(4).into(),
            row![self.small_button(Some(icon::ROTATE_CCW), "Reset the layout", Message::Edit(Edit::LayoutStyle(Box::default())))].into(),
        ];
        self.section(icon::LAYOUT_TEMPLATE, "Layout editor", rows)
    }
}
